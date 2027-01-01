# NEWS PULSE

**Your World. Your News. Your AI.**

An AI powered Android news app with Tamil, English, Hindi and Tanglish support.

## Features

- Latest news with images, categories, search and topics
- Saved articles for each user
- AI chat that explains news in simple words
- Voice assistant: speak in any language, hear a natural reply
- Email and Google login

## Tech stack

| Part | Technology |
|---|---|
| Android app | Kotlin, XML, Glide |
| Login | Firebase Authentication |
| Backend | Node.js, Express |
| News | GNews API |
| AI and voice | Google Gemini API |

## Run it locally

1. Create `backend/.env` with `GEMINI_API_KEY`, `GNEWS_API_KEY` and `PORT=5000`.
2. In `backend`, run `npm install`, then `node server.js`.
3. Create a Firebase project and put your `google-services.json` in `app/`.
4. Set the backend address in `Backend.kt`, then run the app from Android Studio.

## Created by

Pugazhenthi R and Yuvarajeshwari S