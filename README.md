$p = "$HOME\AndroidStudioProjects\NewsPulse"
$shots = "$p\docs\screenshots"
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
$readme = @'
<div align="center">

# NEWS PULSE

**Your World. Your News. Your AI.**

An Android news app with an AI assistant you can chat with or talk to,
in English, Tamil, Hindi and Tanglish.

</div>

## Contents

- [Screenshots](#screenshots)
- [Features](#features)
- [How to login](#how-to-login)
- [How to use the app](#how-to-use-the-app)
- [How it works](#how-it-works)
- [Tech stack](#tech-stack)
- [Code structure](#code-structure)
- [Run it on your computer](#run-it-on-your-computer)
- [API routes](#api-routes)
- [Security](#security)
- [Known limits](#known-limits)
- [Created by](#created-by)

## Screenshots

| Login | Home | Search |
|:---:|:---:|:---:|
| <img src="docs/screenshots/login.png" width="230" alt="Login screen"> | <img src="docs/screenshots/home.png" width="230" alt="Home screen with latest news"> | <img src="docs/screenshots/search.png" width="230" alt="Search results"> |

| Saved news | AI chat | Voice assistant |
|:---:|:---:|:---:|
| <img src="docs/screenshots/saved.png" width="230" alt="Saved news screen"> | <img src="docs/screenshots/chat.png" width="230" alt="AI chat screen"> | <img src="docs/screenshots/voice.png" width="230" alt="Voice assistant listening"> |

## Features

| Feature | What it does |
|---|---|
| **Latest news** | Shows headlines with images and opens the full article in the browser |
| **Categories** | All, Technology, Business and Sports on the home screen |
| **Explore** | World, India, Technology, Business, Sports, Science, Health and Entertainment |
| **Search** | Finds news about any topic, such as `cricket` or `ISRO` |
| **Saved news** | Tap the heart to save a story. Each user has a separate list |
| **AI chat** | Answers questions in simple words, in the language you type |
| **Voice assistant** | Detects the language you speak and replies with a natural voice |
| **Login** | Email and password, or Google |
| **Profile** | Change your name, see your saved count, logout |

## How to login

**With email**

1. Open the app and tap **New here? Create account**.
2. Enter your name, email and a password with at least 8 characters.
3. Open the verification link sent to your email. Check Spam if you cannot find it.
4. Return to the app and login.

**With Google**

1. Tap **Continue with Google**.
2. Choose your Google account.

**Forgot your password?** Enter your email, tap **Forgot password?** and open the reset link sent to you.

You stay logged in until you tap **Profile > Logout**.

## How to use the app

1. **Read news:** tap a story to open the full article.
2. **Find news:** type a topic in the search box and press search on the keyboard.
3. **Save news:** tap the heart beside a story, then open **Saved**.
4. **Chat with AI:** open **AI Chat** and type a question.
5. **Talk to AI:** tap the microphone and speak. Tap the circle to send at once, or to interrupt a reply.

## How it works

The app never holds the news or AI keys. It calls the backend, and the backend calls GNews and Gemini.

```mermaid
flowchart LR
    User([User]) --> App[Android app]
    App <--> Auth[Firebase Authentication]
    App -- "request + login token" --> Server[Node.js backend]
    Server --> Check{Valid login?}
    Check -- No --> Reject[401: login again]
    Check -- Yes --> Route{Request type}
    Route -- News --> Cache{Saved in last hour?}
    Cache -- Yes --> Result[Reply to app]
    Cache -- No --> GNews[GNews API]
    GNews --> Result
    Route -- Chat or voice --> Gemini[Google Gemini API]
    Gemini --> Result
    Result --> App
```

### Login flow

```mermaid
flowchart TD
    Open([Open app]) --> Logged{Already logged in?}
    Logged -- Yes --> Home[Home screen]
    Logged -- No --> Login[Login screen]
    Login --> Google[Continue with Google]
    Login --> Email[Email and password]
    Login --> Create[Create account]
    Create --> Mail[Verification email]
    Mail --> Email
    Email --> Verified{Email verified?}
    Verified -- No --> Mail
    Verified -- Yes --> Home
    Google --> Home
```

### Voice flow

```mermaid
sequenceDiagram
    actor U as User
    participant A as App
    participant S as Backend
    participant G as Gemini
    U->>A: Speaks in any language
    A->>A: Records until the user stops
    A->>S: Sends audio and login token
    S->>G: Understand the audio and answer
    G-->>S: Words heard and reply
    S->>G: Turn the reply into speech
    alt Gemini voice is ready
        G-->>S: Natural voice
        S-->>A: Text and voice
    else Limit reached or too slow
        S-->>A: Text only
        A->>A: Uses the phone voice
    end
    A-->>U: Shows and speaks the reply
```

## Tech stack

| Part | Technology |
|---|---|
| Android app | Kotlin, XML layouts |
| Images | Glide |
| Login | Firebase Authentication, Credential Manager |
| Backend | Node.js, Express |
| Login check on the server | jose (Firebase ID tokens) |
| News | GNews API |
| AI chat, listening and voice | Google Gemini API |

## Code structure

```text
NewsPulse/
|-- app/
|   |-- build.gradle.kts              App settings and libraries
|   `-- src/main/
|       |-- AndroidManifest.xml       Screens and permissions
|       |-- java/com/pycompany/newspulse/
|       |   |-- LoginActivity.kt      Email login, Google login, password reset
|       |   |-- MainActivity.kt       Home, search, Explore, Profile, navigation
|       |   |-- AIAssistantActivity.kt  Text chat and voice chat screen
|       |   |-- network/
|       |   |   |-- Backend.kt        Backend address and login token
|       |   |   |-- NewsLoader.kt     Loads and displays news
|       |   |   |-- SavedNews.kt      Saved stories for each user
|       |   |   |-- NewsPulseApi.kt   Sends chat messages
|       |   |   `-- VoiceAssistant.kt Records speech and plays replies
|       |   `-- voice/
|       |       `-- VoiceOverlay.kt   Animated voice screen
|       `-- res/                      Layouts, colors, drawables
|-- backend/
|   |-- server.js                     News, chat and voice routes
|   `-- package.json                  Backend libraries
|-- docs/screenshots/                 Images used in this README
|-- build.gradle.kts                  Project plugins
`-- README.md
```

## Run it on your computer

**You need:** Android Studio, Node.js 22 or newer, a [GNews](https://gnews.io) key, a [Gemini](https://aistudio.google.com) key and a [Firebase](https://console.firebase.google.com) project.

**1. Backend**

Create `backend/.env`:

```env
GEMINI_API_KEY=your_gemini_key
GNEWS_API_KEY=your_gnews_key
PORT=5000
```

Then run:

```bash
cd backend
npm install
node server.js
```

**2. Firebase**

1. Add an Android app with the package name `com.pycompany.newspulse` and your SHA-1 fingerprint.
2. Turn on **Email/Password** and **Google** under Authentication.
3. Download `google-services.json` and put it in the `app` folder.
4. In `backend/server.js`, set `FIREBASE_PROJECT` to your Firebase project ID.

**3. App**

1. For a local backend, set `URL` in `Backend.kt` to `http://127.0.0.1:5000`.
2. Connect the emulator to your computer:

   ```bash
   adb reverse tcp:5000 tcp:5000
   ```

3. Open the project in Android Studio and press **Run**.

## API routes

Every `/api` route needs a Firebase login token in the `Authorization` header.

| Method | Route | Use |
|---|---|---|
| GET | `/` | Checks that the backend is running |
| GET | `/api/news?category=technology` | Latest news in a category |
| GET | `/api/news/search?q=cricket` | Search news |
| POST | `/api/chat` | AI chat reply |
| POST | `/api/voice` | Speech in, text and voice out |

## Security

- API keys stay in `backend/.env`, which is not uploaded to GitHub.
- The backend accepts only logged in users with a verified email.
- Each user has an hourly limit for chat, voice and search.
- Firebase handles passwords. The app and backend never store them.

## Known limits

- The GNews free plan is for development, and its stories can arrive late.
- The natural voice has a daily free limit. After that, the phone voice speaks.
- Voice replies take a few seconds because speech is sent to the server first.

## Created by

**Pugazhenthi R** and **Yuvarajeshwari S**
'@
$line = & $adb devices | Select-String '^(\S+)\s+device\s*$' | Select-Object -First 1
if (-not $line) { "EMULATOR OPEN-LA ILLA. Emulator open pannitu thirumba run pannu"; exit 1 }
$id = $line.Matches[0].Groups[1].Value
New-Item -ItemType Directory -Force $shots | Out-Null
$list = @(
  @('home', 'HOME screen open pannu, news + images theriyanum'),
  @('search', 'Search-la cricket type panni news vara vai'),
  @('saved', 'Rendu news-la heart click panni, SAVED screen open pannu'),
  @('chat', 'AI CHAT open panni oru kelvi kettu reply vara vai'),
  @('voice', 'AI Chat-la mic click pannu, Listening circle theriyanum'),
  @('login', 'Voice close panni, Profile > Logout pannu. LOGIN screen theriyanum (email type pannaadha)')
)
$i = 0
foreach ($x in $list) {
  $i++
  Write-Host ""
  Write-Host "PHOTO $i / 6: $($x[1])" -ForegroundColor Cyan
  $null = Read-Host "Ready aanadhum inga Enter press pannu"
  & $adb -s $id shell screencap -p /sdcard/np_shot.png
  & $adb -s $id pull /sdcard/np_shot.png "$shots\$($x[0]).png" 2>&1 | Out-Null
  if (Test-Path "$shots\$($x[0]).png") { Write-Host "OK: $($x[0]).png" -ForegroundColor Green } else { Write-Host "PHOTO VARALA: $($x[0])" -ForegroundColor Red }
}
& $adb -s $id shell rm /sdcard/np_shot.png
[IO.File]::WriteAllText("$p\README.md", $readme)
$missing = @($list | Where-Object { -not (Test-Path "$shots\$($_[0]).png") })
Push-Location $p
git add README.md docs 2>$null
git commit -q -m "Add full README with screenshots"
Pop-Location
if ($missing.Count -gt 0) { "README READY, aana $($missing.Count) photo varala" } else { "README READY" }
explorer.exe $shots
