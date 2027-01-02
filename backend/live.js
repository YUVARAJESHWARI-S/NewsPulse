// Real time voice: app <-> this server <-> Gemini Live API.
// The app sends 16 kHz PCM sound and gets 24 kHz PCM sound back, both as binary messages.
// Everything else is sent as small JSON messages.
const { WebSocketServer } = require("ws");

// Not every API key can use every live model, so try these in order
const KNOWN_MODELS = [
    process.env.GEMINI_LIVE_MODEL,
    "gemini-3.8-live",
    "gemini-3.1-flash-live-preview",
    "gemini-2.5-flash-native-audio-preview-12-2025"
].filter(Boolean);
const RETRY_MS = 10 * 60 * 1000;
const failedUntil = new Map();
let listedModels;
let workingModel;
const MAX_SESSION_MS = 5 * 60 * 1000;
const IDLE_MS = 60 * 1000;
const READY_MS = 5000;
const MAX_SESSIONS_PER_HOUR = 15;

function instruction() {
    const now = new Date().toLocaleString("en-IN", {
        timeZone: "Asia/Kolkata", dateStyle: "full", timeStyle: "short"
    });
    return [
        "You are NEWS PULSE AI, a friendly voice assistant inside a news app.",
        "Detect the language the user speaks: Tamil, English, Hindi or a mix, and always reply in that language.",
        "Tamil speakers use everyday Tamil Nadu slang mixed with English words. Understand the meaning.",
        "When you speak Tamil, use natural everyday spoken Tamil the way friends in Chennai talk, never formal written Tamil.",
        "Keep each answer to one to three short sentences.",
        "NEWS PULSE was created by Pugazhenthi R and Yuvarajeshwari S. If anyone asks who created, founded or owns you, mention both names and do not mention Google.",
        "Only if the user asks which AI model you use, say Google Gemini.",
        "If you do not know a recent news story, say so and suggest the search box in the app.",
        `The current date and time in India is ${now}. Use it only when asked.`
    ].join(" ");
}

// Asks Google which live models this API key can use
async function findModels(ai) {
    if (!listedModels) {
        listedModels = [];
        try {
            for await (const model of await ai.models.list()) {
                const name = (model.name || "").replace("models/", "");
                if ((model.supportedActions || []).includes("bidiGenerateContent")) listedModels.push(name);
            }
            console.log("Live models on this key:", listedModels.join(", ") || "none");
        } catch (error) {
            listedModels = undefined;
            console.log("Could not list live models:", error.message);
        }
    }
    const listed = listedModels || [];
    const extra = listed.filter((name) => /live|native-audio/.test(name) && !/transcri|translat|duplex/.test(name));
    const known = listed.length ? KNOWN_MODELS.filter((name) => listed.includes(name)) : KNOWN_MODELS;
    return [...new Set([workingModel, ...known, ...extra].filter(Boolean))]
        .filter((name) => (failedUntil.get(name) || 0) < Date.now());
}

function attachLive({ server, ai, checkLogin }) {
    const wss = new WebSocketServer({ noServer: true, maxPayload: 64 * 1024 });
    const active = new Map();
    const started = new Map();

    server.on("upgrade", async (req, socket, head) => {
        socket.on("error", () => {});
        const refuse = (status) => {
            socket.write(`HTTP/1.1 ${status}\r\nConnection: close\r\n\r\n`);
            socket.destroy();
        };
        if (req.url.split("?")[0] !== "/api/live") return refuse("404 Not Found");

        let userId;
        try {
            userId = await checkLogin((req.headers.authorization || "").replace(/^Bearer /, ""));
        } catch {
            return refuse("401 Unauthorized");
        }

        const hourAgo = Date.now() - 3600000;
        const recent = (started.get(userId) || []).filter((time) => time > hourAgo);
        if (recent.length >= MAX_SESSIONS_PER_HOUR) return refuse("429 Too Many Requests");
        if (started.size > 2000) started.clear();
        started.set(userId, [...recent, Date.now()]);

        wss.handleUpgrade(req, socket, head, (app) => {
            active.get(userId)?.close(1000, "New session");
            active.set(userId, app);
            app.on("close", () => {
                if (active.get(userId) === app) active.delete(userId);
            });
            talk(app, ai);
        });
    });
}

// Opens a session with one model. Resolves when Gemini is ready, rejects if it refuses.
function openSession(ai, model, { onMessage, onClose }) {
    return new Promise((resolve, reject) => {
        let session;
        let ready = false;
        let settled = false;
        const fail = (reason) => {
            if (settled) return;
            settled = true;
            clearTimeout(timer);
            session?.close();
            reject(new Error(reason || "closed"));
        };
        const finish = () => {
            if (settled || !session || !ready) return;
            settled = true;
            clearTimeout(timer);
            resolve(session);
        };
        const timer = setTimeout(() => fail("no answer in 5 seconds"), READY_MS);

        ai.live.connect({
            model,
            config: {
                responseModalities: ["AUDIO"],
                systemInstruction: instruction(),
                speechConfig: { voiceConfig: { prebuiltVoiceConfig: { voiceName: "Sulafat" } } },
                inputAudioTranscription: {},
                outputAudioTranscription: {},
                realtimeInputConfig: {
                    automaticActivityDetection: { prefixPaddingMs: 200, silenceDurationMs: 800 }
                }
            },
            callbacks: {
                onmessage: (message) => {
                    if (message.setupComplete) {
                        ready = true;
                        finish();
                    }
                    if (message.serverContent) onMessage(message.serverContent);
                },
                onerror: (error) => console.log(`Live voice error (${model}):`, error.message),
                onclose: (event) => {
                    if (!settled) fail(`${event.code} ${event.reason}`);
                    else if (ready) onClose();
                }
            }
        }).then((opened) => {
            session = opened;
            if (settled) session.close();
            else finish();
        }, (error) => fail(error.message));
    });
}

async function talk(app, ai) {
    let gemini;
    let lastSpeech = Date.now();

    const send = (data) => {
        if (app.readyState === app.OPEN) app.send(JSON.stringify(data));
    };
    const maxTimer = setTimeout(() => app.close(), MAX_SESSION_MS);
    const idleTimer = setInterval(() => {
        if (gemini && Date.now() - lastSpeech > IDLE_MS) app.close();
    }, 5000);

    app.on("error", () => {});
    app.on("close", () => {
        clearTimeout(maxTimer);
        clearInterval(idleTimer);
        gemini?.close();
    });
    app.on("message", (data, isBinary) => {
        if (!gemini) return;
        if (isBinary) {
            gemini.sendRealtimeInput({
                audio: { data: data.toString("base64"), mimeType: "audio/pcm;rate=16000" }
            });
        } else if (data.toString().includes("sendNow")) {
            gemini.sendRealtimeInput({ audioStreamEnd: true });
        }
    });

    const onMessage = (content) => {
        lastSpeech = Date.now();
        if (content.inputTranscription?.text) send({ heard: content.inputTranscription.text });
        if (content.outputTranscription?.text) send({ say: content.outputTranscription.text });
        for (const part of content.modelTurn?.parts || []) {
            if (part.inlineData?.data && app.readyState === app.OPEN) {
                app.send(Buffer.from(part.inlineData.data, "base64"), { binary: true });
            }
        }
        if (content.interrupted) send({ interrupted: true });
        if (content.turnComplete) send({ done: true });
    };

    for (const model of await findModels(ai)) {
        if (app.readyState !== app.OPEN) return;
        try {
            const session = await openSession(ai, model, { onMessage, onClose: () => app.close() });
            if (app.readyState !== app.OPEN) return session.close();
            gemini = session;
            workingModel = model;
            lastSpeech = Date.now();
            console.log("LIVE VOICE ON:", model);
            return send({ ready: true });
        } catch (error) {
            failedUntil.set(model, Date.now() + RETRY_MS);
            if (workingModel === model) workingModel = undefined;
            console.log(`Live voice refused (${model}): ${error.message}`);
        }
    }
    console.log("LIVE VOICE OFF: using the slower voice");
    send({ error: "Live voice is not available" });
    app.close();
}

module.exports = { attachLive };
