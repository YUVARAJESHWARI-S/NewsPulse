// NEWS PULSE website. Uses the same server as the Android app.
const $ = (id) => document.getElementById(id);
const CATEGORIES = { general: "All", technology: "Technology", business: "Business", sports: "Sports", entertainment: "Entertainment", science: "Science", health: "Health", world: "World" };
const IDEAS = ["Explain today's technology trends", "Explain AI in simple Tamil", "What is happening around the world?"];
const SDK = "https://www.gstatic.com/firebasejs/10.14.1/";

let config = {}, fb = null, auth = null, user = null, category = "general", newUser = false, newsRequest = 0;

function make(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text) node.textContent = text;
  return node;
}
function notice(id, text) { $(id).textContent = text || ""; $(id).hidden = !text; }
const webLink = (url) => /^https?:\/\//i.test(url || "") ? url : "";

// ---------- Server ----------
async function api(path, options = {}) {
  const headers = { ...options.headers };
  if (user) headers.Authorization = "Bearer " + await user.getIdToken();
  const response = await fetch(path, { ...options, headers });
  if (response.status === 401) { openLogin(); throw new Error("Please login to continue."); }
  return response;
}

// ---------- Saved news ----------
function readSaved() {
  try { const list = JSON.parse(localStorage.getItem("saved")); return Array.isArray(list) ? list : []; } catch { return []; }
}
function toggleSaved(article) {
  const list = readSaved(), rest = list.filter((a) => a.url !== article.url), adding = rest.length === list.length;
  try { localStorage.setItem("saved", JSON.stringify(adding ? [article, ...rest].slice(0, 100) : rest)); } catch { return !adding; }
  return adding;
}
function showSaved() {
  const list = readSaved();
  $("savedList").replaceChildren(...(list.length ? list.map((a) => card(a)) : [make("p", "muted", "Nothing saved yet. Press Save on any news to keep it here.")]));
}

// ---------- News ----------
function card(article, big) {
  const box = make("article", big ? "top" : "item"), text = make("div", "text"), title = make("h3"), link = make("a", "", article.title), url = webLink(article.url);
  if (url) { link.href = url; link.target = "_blank"; link.rel = "noopener noreferrer"; }
  title.append(link);
  const photo = make("div", "photo"), image = webLink(article.image);
  if (image) {
    const img = make("img");
    img.alt = ""; img.referrerPolicy = "no-referrer"; img.loading = big ? "eager" : "lazy";
    img.onerror = () => img.remove();
    img.src = image; photo.append(img);
  }
  const meta = make("div", "meta"), from = make("span"), date = new Date(article.publishedAt);
  from.append(make("b", "", article.source?.name || "News"));
  if (!isNaN(date)) from.append(" · " + date.toLocaleDateString("en-IN", { day: "numeric", month: "short" }));
  const save = make("button", "save"), label = (on) => { save.textContent = on ? "Saved ✓" : "Save"; save.setAttribute("aria-pressed", on); };
  save.type = "button"; label(readSaved().some((a) => a.url === article.url));
  save.onclick = () => { label(toggleSaved(article)); if (location.hash === "#saved") showSaved(); };
  meta.append(from, save);
  text.append(title, make("p", "about", article.description), meta);
  box.append(photo, text);
  return box;
}

async function loadNews(path, title) {
  const request = ++newsRequest;
  notice("status", "Loading news...");
  const slow = setTimeout(() => request === newsRequest && notice("status", "The free server is waking up. This can take up to a minute."), 5000);
  try {
    const body = await (await api(path)).json();
    if (request !== newsRequest) return;
    if (!Array.isArray(body.articles)) throw new Error(typeof body.message === "string" ? body.message : "News is not available right now. Please try again.");
    notice("status", body.articles.length ? "" : "No news found. Try another word.");
    const [first, ...rest] = body.articles, parts = [];
    if (first) parts.push(card(first, true));
    if (rest.length) {
      const list = make("div", "list"), section = make("div");
      list.append(...rest.map((a) => card(a)));
      section.append(make("h2", "", title), list); parts.push(section);
    }
    $("news").replaceChildren(...parts);
  } catch (error) {
    if (request === newsRequest) notice("status", error instanceof TypeError ? "Cannot reach the server. Check your internet and try again." : error.message);
  } finally { clearTimeout(slow); }
}
function pickCategory(name) {
  if (name !== "general" && !user) return openLogin("Login to see " + CATEGORIES[name] + " news.");
  category = name; $("query").value = ""; markCategory(name);
  loadNews("/api/news?category=" + name, name === "general" ? "Trending Today" : CATEGORIES[name] + " news");
}
function markCategory(name) {
  for (const b of $("categories").children) b.setAttribute("aria-pressed", b.dataset.name === name);
}
for (const [name, label] of Object.entries(CATEGORIES)) {
  const b = make("button", "", label);
  b.type = "button"; b.dataset.name = name; b.onclick = () => pickCategory(name);
  $("categories").append(b);
}
$("search").onsubmit = (event) => {
  event.preventDefault();
  const q = $("query").value.trim();
  if (!q) return pickCategory("general");
  if (!user) return openLogin("Login to search news.");
  markCategory("");
  loadNews("/api/news/search?q=" + encodeURIComponent(q), "Results for “" + q + "”");
};

// ---------- AI chat ----------
function bubble(text, mine) {
  const node = make("div", mine ? "bubble me" : "bubble", text);
  $("messages").append(node); node.scrollIntoView({ block: "nearest" });
  return node;
}
let busy = false;
function setBusy(on) { busy = on; $("ask").querySelector(".primary").disabled = on; $("mic").disabled = on; }
async function ask(message) {
  if (busy || !message) return;
  if (!user) return openLogin("Login to chat with NEWS PULSE AI.");
  $("message").value = ""; bubble(message, true);
  const answer = bubble("Thinking...");
  setBusy(true);
  try {
    const body = await (await api("/api/chat", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ message }) })).json();
    answer.textContent = body.reply || body.message || "AI error. Please try again.";
  } catch (error) { answer.textContent = error instanceof TypeError ? "Cannot reach the server. Please try again." : error.message; }
  setBusy(false); answer.scrollIntoView({ block: "nearest" });
}
$("ask").onsubmit = (event) => { event.preventDefault(); ask($("message").value.trim()); };
for (const idea of IDEAS) { const b = make("button", "", idea); b.type = "button"; b.onclick = () => ask(idea); $("ideas").append(b); }

// ---------- Voice: same /api/voice as the app ----------
let recorder = null, speaker = null;
$("mic").onclick = async () => {
  if (recorder) return recorder.stop();
  if (!user) return openLogin("Login to talk with NEWS PULSE AI.");
  speaker?.close(); speaker = new AudioContext({ sampleRate: 24000 }); window.speechSynthesis?.cancel();
  $("mic").disabled = true;
  let stream;
  try { stream = await navigator.mediaDevices.getUserMedia({ audio: { channelCount: 1, echoCancellation: true, noiseSuppression: true } }); }
  catch { bubble("Please allow the microphone to speak."); return; }
  finally { $("mic").disabled = false; }

  const context = new AudioContext({ sampleRate: 16000 }), source = context.createMediaStreamSource(stream), node = context.createScriptProcessor(4096, 1, 1), parts = [];
  const note = bubble("Listening... Press the mic again when you finish.");
  let spoke = false, quiet = 0, total = 0;
  const stop = () => {
    if (!recorder) return;
    recorder = null; $("mic").classList.remove("on"); $("mic").setAttribute("aria-label", "Speak");
    node.disconnect(); source.disconnect(); stream.getTracks().forEach((t) => t.stop()); context.close();
    if (spoke) sendVoice(wav(parts), note); else note.textContent = "I did not hear anything. Please try again.";
  };
  recorder = { stop }; $("mic").classList.add("on"); $("mic").setAttribute("aria-label", "Stop");
  node.onaudioprocess = (event) => {
    const input = event.inputBuffer.getChannelData(0), seconds = input.length / 16000;
    parts.push(Float32Array.from(input)); total += seconds;
    const level = Math.sqrt(input.reduce((sum, v) => sum + v * v, 0) / input.length);
    if (level > 0.015) { spoke = true; quiet = 0; } else quiet += seconds;
    if (total > 45 || (spoke ? quiet > 2.2 : quiet > 15)) stop();
  };
  source.connect(node); node.connect(context.destination);
};
function wav(parts) {
  const length = parts.reduce((n, p) => n + p.length, 0), view = new DataView(new ArrayBuffer(44 + length * 2));
  const word = (at, text) => [...text].forEach((c, i) => view.setUint8(at + i, c.charCodeAt(0)));
  word(0, "RIFF"); view.setUint32(4, 36 + length * 2, true); word(8, "WAVEfmt ");
  view.setUint32(16, 16, true); view.setUint16(20, 1, true); view.setUint16(22, 1, true);
  view.setUint32(24, 16000, true); view.setUint32(28, 32000, true); view.setUint16(32, 2, true); view.setUint16(34, 16, true);
  word(36, "data"); view.setUint32(40, length * 2, true);
  let at = 44;
  for (const part of parts) for (const v of part) { view.setInt16(at, Math.max(-1, Math.min(1, v)) * 32767, true); at += 2; }
  return view.buffer;
}
async function sendVoice(audio, note) {
  note.textContent = "Thinking..."; setBusy(true);
  let reply = null, said = "", playAt = 0;
  const play = (base64) => {
    const bytes = Uint8Array.from(atob(base64), (c) => c.charCodeAt(0)), count = bytes.length >> 1, view = new DataView(bytes.buffer);
    if (!count) return;
    const buffer = speaker.createBuffer(1, count, 24000), data = buffer.getChannelData(0);
    for (let i = 0; i < count; i++) data[i] = view.getInt16(i * 2, true) / 32768;
    const source = speaker.createBufferSource();
    source.buffer = buffer; source.connect(speaker.destination);
    playAt = Math.max(playAt, speaker.currentTime + 0.05); source.start(playAt); playAt += buffer.duration;
  };
  const handle = (line) => {
    if (!line.trim()) return;
    const data = JSON.parse(line);
    if (data.heard) { note.textContent = data.heard; note.classList.add("me"); reply = bubble("Thinking..."); }
    if (data.say) { said = data.say; (reply = reply || note).textContent = said; }
    if (data.audio) play(data.audio);
    if (data.phone && window.speechSynthesis) {
      const speech = new SpeechSynthesisUtterance(said);
      speech.lang = /[\u0B80-\u0BFF]/.test(said) ? "ta-IN" : /[\u0900-\u097F]/.test(said) ? "hi-IN" : "en-IN";
      speechSynthesis.speak(speech);
    }
    if (data.error) throw new Error(data.error);
  };
  try {
    const response = await api("/api/voice", { method: "POST", headers: { "Content-Type": "audio/wav" }, body: audio });
    if (!response.ok) throw new Error((await response.json()).reply);
    const reader = response.body.getReader(), decoder = new TextDecoder();
    let text = "";
    while (true) {
      const { value, done } = await reader.read();
      text += decoder.decode(value, { stream: !done });
      const lines = text.split("\n"); text = lines.pop();
      lines.forEach(handle);
      if (done) break;
    }
    handle(text);
    if (!said) (reply || note).textContent = "I could not hear that clearly. Please try again.";
  } catch (error) { (reply || note).textContent = error instanceof TypeError ? "Cannot reach the server. Please try again." : error.message; }
  setBusy(false);
}

// ---------- Login ----------
function openLogin(text) {
  notice("loginStatus", fb ? text : "Login is not ready yet. Please try again later.");
  if (!$("login").open) $("login").showModal();
}
function setNewUser(on) {
  newUser = on; notice("loginStatus", "");
  $("loginTitle").textContent = on ? "Create account" : "Welcome back";
  $("loginButton").textContent = on ? "Create account" : "Login";
  $("switch").textContent = on ? "Already have an account? Login" : "New here? Create account";
  $("password").autocomplete = on ? "new-password" : "current-password";
  $("forgot").hidden = on;
}
const LOGIN_ERRORS = {
  "auth/invalid-credential": "Email or password is wrong.", "auth/wrong-password": "Email or password is wrong.", "auth/user-not-found": "Email or password is wrong.",
  "auth/email-already-in-use": "This email already has an account. Please login.", "auth/weak-password": "Use at least 6 characters for the password.",
  "auth/invalid-email": "Please check the email.", "auth/too-many-requests": "Too many tries. Please wait and try again.",
  "auth/network-request-failed": "Please check your internet.", "auth/popup-blocked": "Please allow pop-ups and try again.",
  "auth/unauthorized-domain": "Google login is not turned on for this website yet. Please use email."
};
async function tryLogin(work) {
  if (!fb) return openLogin();
  notice("loginStatus", ""); $("loginButton").disabled = $("google").disabled = true;
  try { await work(); }
  catch (error) {
    if (!["auth/popup-closed-by-user", "auth/cancelled-popup-request"].includes(error.code)) notice("loginStatus", LOGIN_ERRORS[error.code] || "Login failed. Please try again.");
  }
  $("loginButton").disabled = $("google").disabled = false;
}
$("loginForm").onsubmit = (event) => {
  event.preventDefault();
  tryLogin(async () => {
    const email = $("email").value.trim(), password = $("password").value;
    const result = await (newUser ? fb.createUserWithEmailAndPassword : fb.signInWithEmailAndPassword)(auth, email, password);
    if (result.user.emailVerified) return;
    await fb.sendEmailVerification(result.user).catch(() => {});
    await fb.signOut(auth);
    setNewUser(false);
    notice("loginStatus", "We sent a link to your email. Open it, then login here. Check the spam folder too.");
  });
};
$("google").onclick = () => tryLogin(() => fb.signInWithPopup(auth, new fb.GoogleAuthProvider()));
$("forgot").onclick = () => {
  const email = $("email").value.trim();
  if (!email) return notice("loginStatus", "Type your email first.");
  tryLogin(async () => { await fb.sendPasswordResetEmail(auth, email); notice("loginStatus", "If this email has an account, a reset link is on its way."); });
};
$("switch").onclick = () => setNewUser(!newUser);
$("closeLogin").onclick = () => $("login").close();
$("account").onclick = () => { if (!user) return openLogin(); if (confirm("Logout from NEWS PULSE?")) fb.signOut(auth); };

async function startLogin() {
  config = await (await fetch("/web-config")).json();
  if (webLink(config.apk)) { $("apk").href = config.apk; $("apk").hidden = false; }
  if (!config.firebaseKey) return;
  const [{ initializeApp }, sdk] = await Promise.all([import(SDK + "firebase-app.js"), import(SDK + "firebase-auth.js")]);
  auth = sdk.getAuth(initializeApp({ apiKey: config.firebaseKey, authDomain: config.project + ".firebaseapp.com", projectId: config.project }));
  fb = sdk;
  fb.onAuthStateChanged(auth, (current) => {
    user = current && current.emailVerified ? current : null;
    const name = user ? (user.displayName || user.email.split("@")[0]) : "";
    $("hello").textContent = name ? "Hello, " + name + " 👋" : "Hello 👋";
    $("account").textContent = name ? "Logout" : "Login";
    if (user) { $("password").value = ""; $("login").close(); }
    else if (category !== "general") pickCategory("general");
  });
}

// ---------- Pages ----------
function showPage() {
  const page = ["saved", "chat"].includes(location.hash.slice(1)) ? location.hash.slice(1) : "home";
  for (const name of ["home", "saved", "chat"]) $(name).hidden = name !== page;
  for (const a of document.querySelectorAll("nav a")) a.hash === "#" + page ? a.setAttribute("aria-current", "page") : a.removeAttribute("aria-current");
  if (page === "saved") showSaved();
  scrollTo(0, 0);
}
addEventListener("hashchange", showPage);
showPage();
pickCategory("general");
startLogin().catch((error) => console.error("Login setup failed", error));
