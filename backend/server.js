
const express = require("express");
const cors = require("cors");
const path = require("path");
require("dotenv").config();
const { GoogleGenAI } = require("@google/genai");

const app = express();
const PORT = process.env.PORT || 5000;

const ai = new GoogleGenAI({
    apiKey: process.env.GEMINI_API_KEY
});

app.use(cors());
app.use(express.json());

// Website: public folder-la irukku. Same link-la open aagum
app.use(express.static(path.join(__dirname, "public")));

// Website-kku theva padura public settings (secret keys illa)
app.get("/web-config", (req, res) => {
    res.json({
        firebaseKey: process.env.FIREBASE_WEB_KEY || null,
        project: FIREBASE_PROJECT,
        apk: process.env.APK_URL || null
    });
});

// Backend health check
app.get("/health", (req, res) => {
    res.json({
        success: true,
        message: "NEWS PULSE Backend is running!"
    });
});

// AI Chat endpoint
// AI guesses the time unless we tell it
function nowText() {
    const now = new Date().toLocaleString("en-IN", {
        timeZone: "Asia/Kolkata", dateStyle: "full", timeStyle: "short"
    });
    return `The current date and time in India is ${now}. Use it only when the user asks about the date or time. `;
}

// ---------- Online safety: login check, limits, news cache ----------
app.set("trust proxy", 1);
const FIREBASE_PROJECT = "newspulse-3472f";
let firebaseKeys;

async function checkLogin(token) {
    const { createRemoteJWKSet, jwtVerify } = await import("jose");
    firebaseKeys = firebaseKeys || createRemoteJWKSet(new URL(
        process.env.FIREBASE_KEYS_URL ||
        "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"
    ));
    const { payload } = await jwtVerify(token, firebaseKeys, {
        issuer: `https://securetoken.google.com/${FIREBASE_PROJECT}`,
        audience: FIREBASE_PROJECT,
        algorithms: ["RS256"]
    });
    if (!payload.sub || !payload.email_verified) throw new Error("Email not verified");
    return payload.sub;
}

// Login illama top headlines mattum paakalam. Cache irukkuradhala GNews limit theerathu
const GUEST_NEWS = "/api/news?category=general";

app.use("/api", async (req, res, next) => {
    if (req.method === "GET" && req.originalUrl === GUEST_NEWS) return next();
    const token = (req.headers.authorization || "").replace(/^Bearer /, "");
    try {
        req.userId = await checkLogin(token);
        next();
    } catch (error) {
        console.log("Login check failed:", error.code || error.message);
        res.status(401).json({ success: false, reply: "Please login again.", message: "Please login again." });
    }
});

// Ovvoru user-kum oru mani nerathukku limit
const usage = new Map();
function hourlyLimit(name, max) {
    return (req, res, next) => {
        const key = `${name}:${req.userId}:${Math.floor(Date.now() / 3600000)}`;
        const count = (usage.get(key) || 0) + 1;
        if (usage.size > 5000) usage.clear();
        usage.set(key, count);
        if (count <= max) return next();
        const text = "You reached the limit for this hour. Please try again later.";
        res.status(429).json({ success: false, reply: text, message: text });
    };
}
app.use("/api/chat", hourlyLimit("chat", 40));
app.use("/api/voice", hourlyLimit("voice", 30));
app.use("/api/news/search", hourlyLimit("search", 20));

// GNews free limit save panna: adhe news-a 1 hour varaikkum thirumba use pannum
const newsCache = new Map();
app.use("/api/news", (req, res, next) => {
    const key = req.originalUrl.toLowerCase();
    const saved = newsCache.get(key);
    if (saved && Date.now() - saved.time < 3600000) return res.json(saved.body);

    const original = res.json.bind(res);
    res.json = (body) => {
        const good = res.statusCode < 400 && body && Array.isArray(body.articles);
        if (good) {
            if (newsCache.size > 300) newsCache.clear();
            newsCache.set(key, { time: Date.now(), body });
        } else if (saved) {
            res.status(200);
            return original(saved.body);
        }
        return original(body);
    };
    next();
});
// ---------- Online safety end ----------
app.post("/api/chat", async (req, res) => {
    const { message } = req.body;

    if (!message || !message.trim()) {
        return res.status(400).json({
            success: false,
            message: "Please enter a message."
        });
    }

    try {
        const interaction = await ai.interactions.create({
            model: "gemini-3.5-flash-lite",
            system_instruction:
                nowText() + "You are NEWS PULSE AI. Reply briefly in simple words. Reply in the same language and style the user writes in: English, Tamil, Hindi or Tanglish. Tanglish means Tamil written in English letters, so reply to Tanglish in Tanglish. NEWS PULSE was founded and developed by Pugazhenthi R and Yuvarajeshwari S. If anyone asks who is your founder, creator, developer or owner, answer: I am NEWS PULSE AI, created by Pugazhenthi R and Yuvarajeshwari S. Always mention both names and do not mention Google in that answer. Only if the user directly asks which AI model or technology you use, say that you use the Google Gemini model.",
            input: message
        });

        res.json({
            success: true,
            reply: interaction.output_text
        });

    } catch (error) {
        console.error("Gemini Error:", error);

        res.status(500).json({
            success: false,
            reply: "AI error. Please try again."
        });
    }
});

// GNews Top Headlines
app.get("/api/news", async (req, res) => {
    try {
        const allowedCategories = [
            "general",
            "world",
            "nation",
            "business",
            "technology",
            "entertainment",
            "sports",
            "science",
            "health"
        ];

        const requestedCategory = req.query.category || "general";

        const category = allowedCategories.includes(requestedCategory)
            ? requestedCategory
            : "general";

        if (!process.env.GNEWS_API_KEY) {
            return res.status(500).json({
                success: false,
                message: "GNews API key is missing."
            });
        }

        const params = new URLSearchParams({
            category,
            lang: "en",
            country: "in",
            max: "10"
        });

        const response = await fetch(
            `https://gnews.io/api/v4/top-headlines?${params}`,
            {
                headers: {
                    "X-Api-Key": process.env.GNEWS_API_KEY
                }
            }
        );

        const data = await response.json();

        if (!response.ok) {
            return res.status(response.status).json({
                success: false,
                message: data.errors || "Unable to fetch news."
            });
        }

        res.json({
            success: true,
            totalArticles: data.totalArticles,
            articles: data.articles
        });

    } catch (error) {
        console.error("GNews Error:", error);

        res.status(500).json({
            success: false,
            message: "News service is temporarily unavailable."
        });
    }
});

// GNews Search
app.get("/api/news/search", async (req, res) => {
    try {
        const query = req.query.q;

        if (!query || !query.trim()) {
            return res.status(400).json({
                success: false,
                message: "Please enter a search keyword."
            });
        }

        if (!process.env.GNEWS_API_KEY) {
            return res.status(500).json({
                success: false,
                message: "GNews API key is missing."
            });
        }

        const params = new URLSearchParams({
            q: query.trim(),
            lang: "en",
            country: "in",
            max: "10"
        });

        const response = await fetch(
            `https://gnews.io/api/v4/search?${params}`,
            {
                headers: {
                    "X-Api-Key": process.env.GNEWS_API_KEY
                }
            }
        );

        const data = await response.json();

        if (!response.ok) {
            return res.status(response.status).json({
                success: false,
                message: data.errors || "News search failed."
            });
        }

        res.json({
            success: true,
            totalArticles: data.totalArticles,
            articles: data.articles
        });

    } catch (error) {
        console.error("News Search Error:", error);

        res.status(500).json({
            success: false,
            message: "Unable to search news."
        });
    }
});

// Start server
// Voice chat: audio in, text reply + natural human voice out.
const voiceBlockedUntil = {};

async function firstWorkingModel(models, run) {
    let lastError = new Error("No model available");
    for (const model of models) {
        if ((voiceBlockedUntil[model] || 0) > Date.now()) continue;
        try {
            return await run(model);
        } catch (error) {
            lastError = error;
            const status = error.status || error.statusCode;
            // Free limit mudinja konja neram andha model-a skip pannum
            const minutes = status === 429 || status === 403 || status === 404 ? 30 : 1;
            voiceBlockedUntil[model] = Date.now() + minutes * 60000;
            console.log(`Voice: ${model} not available (${status || error.message})`);
        }
    }
    throw lastError;
}

function speakWithGemini(text) {
    return firstWorkingModel(["gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts"], async (model) => {
        const stream = await ai.interactions.create({
            model,
            stream: true,
            input: [{
                type: "user_input",
                content: [{
                    type: "text",
                    text,
                    annotations: [{
                        type: "speech_metadata",
                        style: "Warm, friendly and natural, like a real person talking to a friend. For Tamil use clear native Tamil Nadu pronunciation."
                    }]
                }]
            }],
            response_format: { type: "audio", mime_type: "audio/l16", sample_rate: 24000 },
            generation_config: { speech_config: [{ voice: "Sulafat" }] }
        }, { retries: { strategy: "none" }, maxRetries: 0 });
        const events = stream[Symbol.asyncIterator]();
        const nextAudio = async () => {
            while (true) {
                const { value, done } = await events.next();
                if (done) return null;
                if (value.event_type === "error") throw new Error(JSON.stringify(value.error));
                if (value.delta && value.delta.type === "audio" && value.delta.data) return value.delta.data;
            }
        };
        const first = await nextAudio();
        if (!first) throw new Error("No audio returned");
        return { first, nextAudio };
    });
}

// 3 second-la voice varala na phone voice use pannum
function voiceWithin(promise, ms) {
    let timer;
    const late = new Promise((_, reject) => {
        timer = setTimeout(() => reject(new Error("Voice too slow")), ms);
    });
    return Promise.race([promise, late]).finally(() => clearTimeout(timer));
}

app.post("/api/voice", express.raw({ type: "audio/wav", limit: "5mb" }), async (req, res) => {
    if (!Buffer.isBuffer(req.body) || req.body.length < 1000) {
        return res.status(400).json({ success: false, reply: "No audio received." });
    }

    let closed = false;
    res.on("close", () => { closed = true; });
    const send = (data) => { if (!closed) res.write(JSON.stringify(data) + "\n"); };

    try {
        const started = Date.now();
        const stream = await firstWorkingModel(["gemini-3.5-flash-lite", "gemini-3.8-flash"], (model) =>
            ai.interactions.create({
                model,
                stream: true,
                system_instruction:
                    nowText() + "You are NEWS PULSE AI. Reply briefly in simple words. Reply in the same language and style the user writes in: English, Tamil, Hindi or Tanglish. Tanglish means Tamil written in English letters, so reply to Tanglish in Tanglish. NEWS PULSE was founded and developed by Pugazhenthi R and Yuvarajeshwari S. If anyone asks who is your founder, creator, developer or owner, answer: I am NEWS PULSE AI, created by Pugazhenthi R and Yuvarajeshwari S. Always mention both names and do not mention Google in that answer. Only if the user directly asks which AI model or technology you use, say that you use the Google Gemini model." +
                    " The user is speaking to you in an audio message. Detect the spoken language yourself: Tamil, English, Hindi or a mix. Tamil speakers use everyday Tamil Nadu slang mixed with English words, so understand the meaning, not only single words. Reply in the language they spoke. For voice, if they spoke Tamil or Tanglish, always reply in Tamil script, using natural everyday spoken Tamil (pechu Tamil) the way friends in Chennai talk, never formal written Tamil. Write common English words in Tamil script too. Write numbers as words. Write exactly two parts. First line: HEARD: then the exact words the user said. Next line: REPLY: then the answer in one to three short sentences, plain text without symbols. If there is no clear speech, leave both empty.",
                input: [
                    { type: "audio", data: req.body.toString("base64"), mime_type: "audio/wav" },
                    { type: "text", text: "Listen to this audio and answer the user." }
                ],
                generation_config: { thinking_level: "low" }
            }, { retries: { strategy: "none" }, maxRetries: 0 })
        );

        res.setHeader("Content-Type", "application/x-ndjson; charset=utf-8");
        let text = "";
        let heard = null;
        let firstPart = "";
        let firstVoice = null;

        const startVoice = (part) => {
            const voice = speakWithGemini(part);
            voice.catch(() => {});
            return voice;
        };

        for await (const event of stream) {
            if (event.event_type === "error") throw new Error(JSON.stringify(event.error));
            if (!event.delta || event.delta.type !== "text") continue;
            text += event.delta.text;

            if (heard === null) {
                const match = text.match(/HEARD:\s*([\s\S]*?)\s*REPLY:\s*/i);
                if (!match) continue;
                heard = match[1].trim();
                send({ heard });
                text = text.slice(match.index + match[0].length);
            }

            // Mudhal sentence mudinjadhume voice ready panna aarambikkum
            if (!firstVoice && /[\p{L}\p{N}]/u.test(heard)) {
                const sentence = text.match(/^\s*[\s\S]{12,}?[.?!\u0964](?=\s)/);
                if (sentence) {
                    firstPart = sentence[0];
                    firstVoice = startVoice(firstPart.trim());
                }
            }
        }
        const textTime = Date.now() - started;

        const reply = text.replace(/^\s*(HEARD|REPLY):\s*/i, "").trim();
        const heardSomething = heard === null || /[\p{L}\p{N}]/u.test(heard);
        if (reply && heardSomething) {
            const rest = firstVoice ? text.slice(firstPart.length).trim() : "";
            const voices = [firstVoice || startVoice(reply)];
            if (rest) voices.push(startVoice(rest));

            let audioSent = false;
            try {
                for (const pending of voices) {
                    const voice = await voiceWithin(pending, audioSent ? 15000 : 3000);
                    if (!audioSent) {
                        // Letters-um voice-um onna varum
                        send({ say: reply });
                        audioSent = true;
                        console.log(`Voice timing: text ${textTime} ms, voice ${Date.now() - started} ms`);
                    }
                    let chunk = voice.first;
                    while (chunk && !closed) {
                        send({ audio: chunk });
                        chunk = await voice.nextAudio();
                    }
                }
            } catch (error) {
                console.log("Voice: using phone voice -", error.message);
                if (!audioSent) {
                    send({ say: reply });
                    send({ phone: true });
                }
            }
        }
        send({ done: true });
        res.end();
    } catch (error) {
        console.error("Voice Error:", error);
        if (res.headersSent) {
            send({ error: "AI is busy. Please try again." });
            res.end();
        } else {
            res.status(500).json({ success: false, reply: "AI is busy. Please try again." });
        }
    }
});
const server = app.listen(PORT, () => {
    console.log(`NEWS PULSE Backend running on port ${PORT}`);
});

// Real time voice
require("./live").attachLive({ server, ai, checkLogin });
