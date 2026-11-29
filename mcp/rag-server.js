#!/usr/bin/env node
"use strict";

const fs = require("fs");
const path = require("path");

const SERVER_INFO = {
  name: "malaysian-finance-rag",
  version: "0.1.0",
};

const DEFAULT_PROTOCOL_VERSION = "2024-11-05";

function getKnowledgeDir() {
  return process.env.FOP_KNOWLEDGE_DIR || "knowledge";
}

const TOOLS = [
  {
    name: "hello_world",
    description:
      "Starter hello-world tool confirming malaysian-finance-rag MCP server connectivity and active knowledge directory.",
    inputSchema: {
      type: "object",
      properties: {
        name: {
          type: "string",
          description: "Optional caller name to greet",
        },
      },
      additionalProperties: false,
    },
  },
  {
    name: "search_knowledge",
    description:
      "Search the Malaysian finance RAG corpus (knowledge/*.md) by keyword query.",
    inputSchema: {
      type: "object",
      properties: {
        query: {
          type: "string",
          description:
            "Search keywords (e.g., BNM, DuitNow, EPF, LHDN, PIDM, ASNB, PTPTN, budget)",
        },
        limit: {
          type: "integer",
          description: "Maximum number of matching passages to return (default: 3)",
        },
      },
      required: ["query"],
      additionalProperties: false,
    },
  },
  {
    name: "get_document",
    description:
      "Retrieve a full Malaysian finance knowledge document by filename from FOP_KNOWLEDGE_DIR.",
    inputSchema: {
      type: "object",
      properties: {
        filename: {
          type: "string",
          description: "Markdown filename inside knowledge/ (e.g., student_budgeting_rules.md)",
        },
      },
      required: ["filename"],
      additionalProperties: false,
    },
  },
];

function listMarkdownFiles(dirPath) {
  try {
    if (!fs.existsSync(dirPath)) {
      return [];
    }
    return fs
      .readdirSync(dirPath)
      .filter((f) => f.endsWith(".md"))
      .sort();
  } catch (_err) {
    return [];
  }
}

function parseHeader(firstLine, fallbackName) {
  const parts = (firstLine || "").split("|");
  if (parts.length >= 4) {
    return {
      source: parts[0].trim(),
      title: parts[1].trim(),
      url: parts[2].trim(),
      updatedDate: parts[3].trim(),
    };
  }
  return {
    source: "FOP-RAG",
    title: fallbackName,
    url: "",
    updatedDate: "",
  };
}

function handleHelloWorld(args) {
  const target =
    args && typeof args.name === "string" && args.name.trim()
      ? args.name.trim()
      : "Malaysian Finance Explorer";
  const knowledgeDir = getKnowledgeDir();
  const files = listMarkdownFiles(knowledgeDir);
  return {
    content: [
      {
        type: "text",
        text: JSON.stringify(
          {
            status: "ok",
            server: SERVER_INFO.name,
            greeting: `Hello, ${target}! Always-on Malaysian Finance RAG MCP server is ready.`,
            knowledgeDir,
            documentsAvailable: files.length,
            files,
          },
          null,
          2
        ),
      },
    ],
  };
}

function handleSearchKnowledge(args) {
  const rawQuery =
    args && typeof args.query === "string" ? args.query.trim() : "";
  const limit =
    args && Number.isInteger(args.limit) && args.limit > 0 ? args.limit : 3;
  const knowledgeDir = getKnowledgeDir();
  const files = listMarkdownFiles(knowledgeDir);

  if (files.length === 0) {
    return {
      content: [
        {
          type: "text",
          text: JSON.stringify(
            {
              query: rawQuery,
              knowledgeDir,
              matches: [],
              note: "Hello World RAG stub: no markdown documents found yet in knowledge directory.",
            },
            null,
            2
          ),
        },
      ],
    };
  }

  const tokens = rawQuery
    .toLowerCase()
    .split(/[^a-z0-9]+/)
    .filter((t) => t.length >= 2);

  const scored = [];
  for (const file of files) {
    const fullPath = path.join(knowledgeDir, file);
    let text = "";
    try {
      text = fs.readFileSync(fullPath, "utf8");
    } catch (_err) {
      continue;
    }
    const lines = text.split(/\r?\n/);
    const header = parseHeader(lines[0], file);
    const body = lines.slice(1).join("\n").trim();
    const haystack = `${header.source} ${header.title} ${body}`.toLowerCase();

    let score = 0;
    for (const token of tokens) {
      if (haystack.includes(token)) {
        score += 1;
      }
    }
    if (score > 0 || tokens.length === 0) {
      scored.push({
        filename: file,
        source: header.source,
        title: header.title,
        url: header.url,
        updatedDate: header.updatedDate,
        score,
        excerpt: body.slice(0, 500),
      });
    }
  }

  scored.sort((a, b) => b.score - a.score || a.filename.localeCompare(b.filename));

  return {
    content: [
      {
        type: "text",
        text: JSON.stringify(
          {
            query: rawQuery,
            knowledgeDir,
            matches: scored.slice(0, limit),
          },
          null,
          2
        ),
      },
    ],
  };
}

function handleGetDocument(args) {
  const filename =
    args && typeof args.filename === "string" ? path.basename(args.filename.trim()) : "";
  const knowledgeDir = getKnowledgeDir();

  if (!filename) {
    return {
      isError: true,
      content: [
        {
          type: "text",
          text: "Missing required argument: filename",
        },
      ],
    };
  }

  const fullPath = path.join(knowledgeDir, filename);
  if (!fs.existsSync(fullPath)) {
    return {
      content: [
        {
          type: "text",
          text: JSON.stringify(
            {
              filename,
              knowledgeDir,
              found: false,
              note: `Starter RAG stub: document '${filename}' does not exist yet in '${knowledgeDir}'.`,
            },
            null,
            2
          ),
        },
      ],
    };
  }

  const content = fs.readFileSync(fullPath, "utf8");
  const firstLine = content.split(/\r?\n/, 1)[0] || "";
  const header = parseHeader(firstLine, filename);

  return {
    content: [
      {
        type: "text",
        text: JSON.stringify(
          {
            filename,
            found: true,
            ...header,
            content,
          },
          null,
          2
        ),
      },
    ],
  };
}

function handleRequest(msg) {
  if (!msg || typeof msg !== "object") {
    return null;
  }

  const { id, method, params } = msg;

  // Notifications have no id and expect no response
  if (id === undefined || id === null) {
    return null;
  }

  if (method === "initialize") {
    const requestedVersion =
      params && typeof params.protocolVersion === "string"
        ? params.protocolVersion
        : DEFAULT_PROTOCOL_VERSION;
    return {
      jsonrpc: "2.0",
      id,
      result: {
        protocolVersion: requestedVersion,
        capabilities: {
          tools: {},
        },
        serverInfo: SERVER_INFO,
      },
    };
  }

  if (method === "ping") {
    return {
      jsonrpc: "2.0",
      id,
      result: {},
    };
  }

  if (method === "tools/list") {
    return {
      jsonrpc: "2.0",
      id,
      result: {
        tools: TOOLS,
      },
    };
  }

  if (method === "tools/call") {
    const toolName = params && params.name;
    const toolArgs = (params && params.arguments) || {};

    if (toolName === "hello_world") {
      return {
        jsonrpc: "2.0",
        id,
        result: handleHelloWorld(toolArgs),
      };
    }
    if (toolName === "search_knowledge") {
      return {
        jsonrpc: "2.0",
        id,
        result: handleSearchKnowledge(toolArgs),
      };
    }
    if (toolName === "get_document") {
      return {
        jsonrpc: "2.0",
        id,
        result: handleGetDocument(toolArgs),
      };
    }

    return {
      jsonrpc: "2.0",
      id,
      error: {
        code: -32601,
        message: `Unknown tool: ${toolName}`,
      },
    };
  }

  return {
    jsonrpc: "2.0",
    id,
    error: {
      code: -32601,
      message: `Method not found: ${method}`,
    },
  };
}

let framingMode = "line";
let buffer = Buffer.alloc(0);

function sendResponse(responseObj) {
  if (!responseObj) {
    return;
  }
  const payload = JSON.stringify(responseObj);
  if (framingMode === "content-length") {
    const byteLength = Buffer.byteLength(payload, "utf8");
    process.stdout.write(`Content-Length: ${byteLength}\r\n\r\n${payload}`);
  } else {
    process.stdout.write(`${payload}\n`);
  }
}

function processBuffer() {
  while (buffer.length > 0) {
    const preview = buffer.slice(0, Math.min(buffer.length, 64)).toString("utf8");
    if (/^Content-Length:/i.test(preview.trimStart())) {
      framingMode = "content-length";
      const headerEnd = buffer.indexOf("\r\n\r\n");
      if (headerEnd === -1) {
        return;
      }
      const headerText = buffer.slice(0, headerEnd).toString("utf8");
      const match = /Content-Length:\s*(\d+)/i.exec(headerText);
      if (!match) {
        buffer = buffer.slice(headerEnd + 4);
        continue;
      }
      const contentLength = parseInt(match[1], 10);
      const bodyStart = headerEnd + 4;
      if (buffer.length < bodyStart + contentLength) {
        return;
      }
      const bodyText = buffer
        .slice(bodyStart, bodyStart + contentLength)
        .toString("utf8");
      buffer = buffer.slice(bodyStart + contentLength);
      dispatchJson(bodyText);
    } else {
      const newlineIdx = buffer.indexOf(0x0a); // '\n'
      if (newlineIdx === -1) {
        return;
      }
      const line = buffer.slice(0, newlineIdx).toString("utf8").trim();
      buffer = buffer.slice(newlineIdx + 1);
      if (line.length > 0) {
        dispatchJson(line);
      }
    }
  }
}

function dispatchJson(rawText) {
  try {
    const parsed = JSON.parse(rawText);
    const response = handleRequest(parsed);
    sendResponse(response);
  } catch (err) {
    sendResponse({
      jsonrpc: "2.0",
      id: null,
      error: {
        code: -32700,
        message: `Parse error: ${err.message}`,
      },
    });
  }
}

process.stdin.on("data", (chunk) => {
  buffer = Buffer.concat([buffer, chunk]);
  processBuffer();
});

process.stdin.on("end", () => {
  if (buffer.length > 0) {
    const trailing = buffer.toString("utf8").trim();
    buffer = Buffer.alloc(0);
    if (trailing.length > 0) {
      dispatchJson(trailing);
    }
  }
});
