"use strict";

const assert = require("node:assert/strict");
const { spawn } = require("node:child_process");
const { createInterface } = require("node:readline");
const path = require("node:path");
const config = require("../../../pi-config/mcp.json");

function client(t, name, origin) {
  const entry = config.mcpServers[name];
  assert.equal(entry.exposure, "direct");
  assert.equal(entry.command, "node");
  const child = spawn(process.execPath, entry.args, {
    cwd: path.resolve(__dirname, "../../.."),
    env: { ...process.env, FOP_API_BASE_URL: origin }, stdio: ["pipe", "pipe", "inherit"],
  });
  t.after(() => child.kill());
  const lines = createInterface({ input: child.stdout })[Symbol.asyncIterator]();
  let id = 0;
  return async (method, params) => {
    child.stdin.write(JSON.stringify({ jsonrpc: "2.0", id: ++id, method, params }) + "\n");
    const line = await lines.next();
    assert.equal(line.done, false, "MCP process exited without responding");
    const reply = JSON.parse(line.value);
    assert.equal(reply.id, id);
    return reply;
  };
}

module.exports = { client };
