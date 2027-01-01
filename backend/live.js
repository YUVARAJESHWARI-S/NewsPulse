// Real time voice: app <-> this server <-> Gemini Live API.
// The app sends 16 kHz PCM sound and gets 24 kHz PCM sound back, both as binary messages.
// Everything else is sent as small JSON messages.
const { WebSocketServer } = require("ws");

const LIVE_MODEL = process.env.GEMINI_LIVE_MODEL || "gemini-3.8-live";
const MAX_SESSION_MS = 5 * 60 * 1000;
const IDLE_MS = 60 * 1000;
const READY_MS = 8000;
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

async function talk(app, ai) {
    let gemini;
    let ready = false;
    let lastSpeech = Date.now();

    const send = (data) => {
        if (app.readyState === app.OPEN) app.send(JSON.stringify(data));
    };
    const end = (error) => {
        if (error) send({ error });
        app.close();
    };

    const readyTimer = setTimeout(() => {
        if (!ready) end("Live voice did not start");
    }, READY_MS);
    const maxTimer = setTimeout(() => end(), MAX_SESSION_MS);
    const idleTimer = setInterval(() => {
        if (Date.now() - lastSpeech > IDLE_MS) end();
    }, 5000);

    app.on("error", () => {});
    app.on("close", () => {
        clearTimeout(readyTimer);
        clearTimeout(maxTimer);
        clearInterval(idleTimer);
        gemini?.close();
    });
    app.on("message", (data, isBinary) => {
        if (!gemini || !ready) return;
        if (isBinary) {
            gemini.sendRealtimeInput({
                audio: { data: data.toString("base64"), mimeType: "audio/pcm;rate=16000" }
            });
        } else if (data.toString().includes("sendNow")) {
            gemini.sendRealtimeInput({ audioStreamEnd: true });
        }
    });

    try {
        gemini = await ai.live.connect({
            model: LIVE_MODEL,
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
                        send({ ready: true });
                    }
                    const content = message.serverContent;
                    if (!content) return;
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
                },
                onerror: (error) => console.log("Live voice error:", error.message),
                onclose: (event) => {
                    if (!ready) console.log("Live voice refused:", event.code, event.reason);
                    end(ready ? undefined : "Live voice is not available");
                }
            }
        });
        if (app.readyState !== app.OPEN) gemini.close();
    } catch (error) {
        console.log("Live voice failed:", error.message);
        end("Live voice is not available");
    }
}

module.exports = { attachLive };
