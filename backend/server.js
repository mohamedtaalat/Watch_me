/**
 * WatchMe AI & Movie Backend Proxy Server (Zero external dependencies, Node.js 18+)
 *
 * Keeps private LLM API keys (GEMINI_API_KEY / OPENAI_API_KEY) and optional TMDB_API_KEY
 * strictly on the server side via environment variables, never in Android source code.
 */

const http = require("node:http");
const fs = require("node:fs");
const path = require("node:path");
const crypto = require("node:crypto");

loadLocalEnvFile(path.join(__dirname, ".env"));

const PORT = Number(process.env.PORT || 3000);
const LLM_PROVIDER = (process.env.LLM_PROVIDER || "gemini").toLowerCase(); // "gemini" | "openai"
const DEFAULT_GEMINI_MODEL = process.env.LLM_MODEL || "gemini-2.5-flash";
const DEFAULT_OPENAI_MODEL = process.env.LLM_MODEL || "gpt-4o-mini";
const OPENAI_BASE_URL = (process.env.OPENAI_BASE_URL || "https://api.openai.com/v1").replace(/\/+$/, "");

function loadLocalEnvFile(filePath) {
  if (!fs.existsSync(filePath)) return;
  const lines = fs.readFileSync(filePath, "utf8").split(/\r?\n/);
  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line || line.startsWith("#")) continue;
    const eqIndex = line.indexOf("=");
    if (eqIndex <= 0) continue;
    const key = line.slice(0, eqIndex).trim();
    let value = line.slice(eqIndex + 1).trim();
    if ((value.startsWith('"') && value.endsWith('"')) || (value.startsWith("'") && value.endsWith("'"))) {
      value = value.slice(1, -1);
    }
    if (!process.env[key]) {
      process.env[key] = value;
    }
  }
}

function sendJson(res, statusCode, data) {
  const body = JSON.stringify(data);
  res.writeHead(statusCode, {
    "Content-Type": "application/json; charset=utf-8",
    "Content-Length": Buffer.byteLength(body)
  });
  res.end(body);
}

function readJsonBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let totalBytes = 0;
    req.on("data", (chunk) => {
      totalBytes += chunk.length;
      if (totalBytes > 2 * 1024 * 1024) {
        reject(new Error("Request payload too large"));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => {
      try {
        const raw = Buffer.concat(chunks).toString("utf8");
        resolve(raw ? JSON.parse(raw) : {});
      } catch {
        reject(new Error("Invalid JSON request body"));
      }
    });
    req.on("error", reject);
  });
}

async function handleGeminiChat(payload) {
  const apiKey = process.env.GEMINI_API_KEY;
  if (!apiKey) {
    const err = new Error("GEMINI_API_KEY environment variable is not set on the backend server.");
    err.statusCode = 500;
    throw err;
  }

  const model = payload.model || DEFAULT_GEMINI_MODEL;
  const contents = [];

  for (const msg of payload.messages || []) {
    if (msg.role === "user") {
      contents.push({
        role: "user",
        parts: [{ text: msg.text || "" }]
      });
    } else if (msg.role === "assistant") {
      if (msg.rawContent && typeof msg.rawContent === "object") {
        contents.push(msg.rawContent);
      } else {
        const parts = [];
        if (msg.text) parts.push({ text: msg.text });
        for (const tc of msg.toolCalls || []) {
          parts.push({
            functionCall: {
              name: tc.name,
              args: tc.arguments || {}
            }
          });
        }
        contents.push({ role: "model", parts });
      }
    } else if (msg.role === "tool") {
      let parsed = { result: msg.resultJson || "" };
      try {
        const obj = JSON.parse(msg.resultJson);
        if (obj && typeof obj === "object" && !Array.isArray(obj)) {
          parsed = obj;
        }
      } catch {
        // keep string wrapper
      }
      contents.push({
        role: "user",
        parts: [
          {
            functionResponse: {
              name: msg.toolName,
              response: { content: parsed }
            }
          }
        ]
      });
    }
  }

  const functionDeclarations = (payload.tools || []).map((t) => {
    const properties = {};
    for (const [key, spec] of Object.entries(t.properties || {})) {
      const prop = {
        type: String(spec.type || "string").toUpperCase(),
        description: spec.description || ""
      };
      if (prop.type === "ARRAY" && spec.itemType) {
        prop.items = { type: String(spec.itemType).toUpperCase() };
      }
      if (Array.isArray(spec.enumValues) && spec.enumValues.length > 0) {
        prop.enum = spec.enumValues;
      }
      properties[key] = prop;
    }

    const parameters = {
      type: "OBJECT",
      properties
    };
    if (Array.isArray(t.required) && t.required.length > 0) {
      parameters.required = t.required;
    }

    return {
      name: t.name,
      description: t.description || "",
      parameters
    };
  });

  const geminiBody = {
    systemInstruction: {
      parts: [{ text: payload.systemPrompt || "" }]
    },
    contents,
    generationConfig: {
      temperature: typeof payload.temperature === "number" ? payload.temperature : 0.2
    }
  };

  if (functionDeclarations.length > 0) {
    geminiBody.tools = [{ functionDeclarations }];
  }

  const url = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent?key=${encodeURIComponent(apiKey)}`;
  const resp = await fetch(url, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(geminiBody)
  });

  const data = await resp.json();
  if (!resp.ok) {
    const err = new Error(data?.error?.message || `Gemini API HTTP ${resp.status}`);
    err.statusCode = resp.status;
    throw err;
  }

  const candidate = data?.candidates?.[0];
  const content = candidate?.content;
  const parts = content?.parts || [];
  const textParts = [];
  const toolCalls = [];

  for (const part of parts) {
    if (typeof part.text === "string" && part.text.trim()) {
      textParts.push(part.text);
    }
    if (part.functionCall && part.functionCall.name) {
      toolCalls.push({
        id: crypto.randomUUID(),
        name: part.functionCall.name,
        arguments: part.functionCall.args || {}
      });
    }
  }

  return {
    text: textParts.join("\n") || null,
    toolCalls,
    rawAssistantContent: content || null,
    finishReason: candidate?.finishReason || null
  };
}

async function handleOpenAiChat(payload) {
  const apiKey = process.env.OPENAI_API_KEY;
  if (!apiKey) {
    const err = new Error("OPENAI_API_KEY environment variable is not set on the backend server.");
    err.statusCode = 500;
    throw err;
  }

  const model = payload.model || DEFAULT_OPENAI_MODEL;
  const messages = [{ role: "system", content: payload.systemPrompt || "" }];

  for (const msg of payload.messages || []) {
    if (msg.role === "user") {
      messages.push({ role: "user", content: msg.text || "" });
    } else if (msg.role === "assistant") {
      const entry = {
        role: "assistant",
        content: msg.text || null
      };
      if (Array.isArray(msg.toolCalls) && msg.toolCalls.length > 0) {
        entry.tool_calls = msg.toolCalls.map((tc) => ({
          id: tc.id,
          type: "function",
          function: {
            name: tc.name,
            arguments: JSON.stringify(tc.arguments || {})
          }
        }));
      }
      messages.push(entry);
    } else if (msg.role === "tool") {
      messages.push({
        role: "tool",
        tool_call_id: msg.callId,
        name: msg.toolName,
        content: msg.resultJson || "{}"
      });
    }
  }

  const tools = (payload.tools || []).map((t) => {
    const properties = {};
    for (const [key, spec] of Object.entries(t.properties || {})) {
      const prop = {
        type: String(spec.type || "string").toLowerCase(),
        description: spec.description || ""
      };
      if (prop.type === "array" && spec.itemType) {
        prop.items = { type: String(spec.itemType).toLowerCase() };
      }
      if (Array.isArray(spec.enumValues) && spec.enumValues.length > 0) {
        prop.enum = spec.enumValues;
      }
      properties[key] = prop;
    }

    return {
      type: "function",
      function: {
        name: t.name,
        description: t.description || "",
        parameters: {
          type: "object",
          properties,
          required: t.required || []
        }
      }
    };
  });

  const openAiBody = {
    model,
    temperature: typeof payload.temperature === "number" ? payload.temperature : 0.2,
    messages
  };
  if (tools.length > 0) {
    openAiBody.tools = tools;
    openAiBody.tool_choice = "auto";
  }

  const resp = await fetch(`${OPENAI_BASE_URL}/chat/completions`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${apiKey}`
    },
    body: JSON.stringify(openAiBody)
  });

  const data = await resp.json();
  if (!resp.ok) {
    const err = new Error(data?.error?.message || `OpenAI API HTTP ${resp.status}`);
    err.statusCode = resp.status;
    throw err;
  }

  const choice = data?.choices?.[0];
  const msg = choice?.message || {};
  const toolCalls = (msg.tool_calls || []).map((tc) => {
    let args = {};
    try {
      args = JSON.parse(tc.function?.arguments || "{}");
    } catch {
      args = {};
    }
    return {
      id: tc.id || crypto.randomUUID(),
      name: tc.function?.name || "",
      arguments: args
    };
  });

  return {
    text: msg.content || null,
    toolCalls,
    rawAssistantContent: null,
    finishReason: choice?.finish_reason || null
  };
}

async function handleTmdbProxy(reqUrl, res) {
  const tmdbKey = process.env.TMDB_API_KEY;
  if (!tmdbKey) {
    return sendJson(res, 503, { error: "TMDB_API_KEY is not configured on the backend server." });
  }

  const tmdbPath = reqUrl.pathname.replace(/^\/api\/tmdb\//, "");
  const upstreamUrl = new URL(`https://api.themoviedb.org/3/${tmdbPath}`);
  for (const [k, v] of reqUrl.searchParams.entries()) {
    upstreamUrl.searchParams.set(k, v);
  }
  upstreamUrl.searchParams.set("api_key", tmdbKey);

  const upstreamResp = await fetch(upstreamUrl.toString());
  const text = await upstreamResp.text();
  res.writeHead(upstreamResp.status, { "Content-Type": "application/json; charset=utf-8" });
  res.end(text);
}

const server = http.createServer(async (req, res) => {
  const reqUrl = new URL(req.url, `http://${req.headers.host || "localhost"}`);

  try {
    if (req.method === "GET" && reqUrl.pathname === "/health") {
      return sendJson(res, 200, {
        status: "ok",
        provider: LLM_PROVIDER,
        model: LLM_PROVIDER === "openai" ? DEFAULT_OPENAI_MODEL : DEFAULT_GEMINI_MODEL,
        llmConfigured: LLM_PROVIDER === "openai" ? Boolean(process.env.OPENAI_API_KEY) : Boolean(process.env.GEMINI_API_KEY),
        tmdbProxyConfigured: Boolean(process.env.TMDB_API_KEY)
      });
    }

    if (req.method === "POST" && reqUrl.pathname === "/api/llm/chat") {
      const payload = await readJsonBody(req);
      const result =
        LLM_PROVIDER === "openai"
          ? await handleOpenAiChat(payload)
          : await handleGeminiChat(payload);
      return sendJson(res, 200, result);
    }

    if (req.method === "GET" && reqUrl.pathname.startsWith("/api/tmdb/")) {
      return await handleTmdbProxy(reqUrl, res);
    }

    return sendJson(res, 404, { error: "Not found" });
  } catch (err) {
    const status = Number(err.statusCode) || 500;
    return sendJson(res, status, { error: err.message || "Internal server error" });
  }
});

server.listen(PORT, () => {
  console.log(`WatchMe AI Backend Proxy listening on http://localhost:${PORT} (provider=${LLM_PROVIDER})`);
});
