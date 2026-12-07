import { test } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";

process.env.DATA_DIR = fs.mkdtempSync(path.join(os.tmpdir(), "rcx-test-"));
delete process.env.ADMIN_PASSWORD;
delete process.env.MASTER_KEY;

import Fastify from "fastify";
import { discoveryInfo, DISCOVERY_PATHS } from "../src/discovery";
import { serverTokenFromEnv, checkMasterKey, credentialsOpenAllowed, SAMPLE_MASTER_KEY } from "../src/config";
import { credentialsDecision, requireCredentialsAccess } from "../src/api/auth";
import { redactUrl } from "../src/util/redact";

test("discovery answers the new path with rcx-server and the old one with jtv-server", () => {
  assert.deepEqual(Object.keys(DISCOVERY_PATHS).sort(), ["/jtv-server", "/rcx-server"]);
  assert.equal(JSON.parse(discoveryInfo()).app, "rcx-server");
  assert.equal(JSON.parse(discoveryInfo("/rcx-server")).app, "rcx-server");
  assert.equal(JSON.parse(discoveryInfo("/jtv-server")).app, "jtv-server");
  assert.equal(JSON.parse(discoveryInfo("/jtv-server")).kind, "full");
});

test("RCX_SERVER_TOKEN wins, JTV_SERVER_TOKEN still works with a deprecation notice", () => {
  const warnings: string[] = [];
  const warn = (m: string) => warnings.push(m);
  assert.equal(serverTokenFromEnv({ RCX_SERVER_TOKEN: "new", JTV_SERVER_TOKEN: "old" }, warn), "new");
  assert.equal(warnings.length, 0);
  assert.equal(serverTokenFromEnv({ JTV_SERVER_TOKEN: "old" }, warn), "old");
  assert.equal(warnings.length, 1);
  assert.ok(!warnings[0].includes("old\""), "the token value is not logged");
  assert.equal(serverTokenFromEnv({}, warn), "");
});

test("the public sample MASTER_KEY is refused, a short one only warns", () => {
  const warnings: string[] = [];
  assert.throws(() => checkMasterKey(SAMPLE_MASTER_KEY), /sample/);
  assert.equal(checkMasterKey("", (m) => warnings.push(m)), "");
  assert.equal(checkMasterKey("a-long-enough-key-123", (m) => warnings.push(m)), "a-long-enough-key-123");
  assert.equal(warnings.length, 0);
  assert.equal(checkMasterKey("short", (m) => warnings.push(m)), "short");
  assert.equal(warnings.length, 1);
});

test("ALLOW_OPEN_CREDENTIALS parsing", () => {
  for (const v of ["1", "true", "YES", "on"]) assert.equal(credentialsOpenAllowed({ ALLOW_OPEN_CREDENTIALS: v }), true, v);
  for (const v of ["", "0", "false", "no", undefined]) assert.equal(credentialsOpenAllowed({ ALLOW_OPEN_CREDENTIALS: v }), false, String(v));
});

test("credentialsDecision: closed by default when no auth is configured", () => {
  const base = { authEnabled: false, allowOpen: false, forwarded: false };
  assert.equal(credentialsDecision({ ...base, authEnabled: true, socketAddress: "203.0.113.9" }), "check");
  assert.equal(credentialsDecision({ ...base, socketAddress: "192.168.1.5" }), "deny");
  assert.equal(credentialsDecision({ ...base, socketAddress: "203.0.113.9" }), "deny");
  assert.equal(credentialsDecision({ ...base, socketAddress: undefined }), "deny");
  assert.equal(credentialsDecision({ ...base, allowOpen: true, socketAddress: "203.0.113.9" }), "allow");
  assert.equal(credentialsDecision({ ...base, socketAddress: "127.0.0.1" }), "allow");
  assert.equal(credentialsDecision({ ...base, socketAddress: "::1" }), "allow");
  // A reverse proxy on localhost forwarding an internet client is not "local".
  assert.equal(credentialsDecision({ ...base, socketAddress: "127.0.0.1", forwarded: true }), "deny");
});

test("requireCredentialsAccess on a real route", async () => {
  const app = Fastify();
  app.get("/api/credentials", { preHandler: requireCredentialsAccess }, async () => ({ ssoToken: "x" }));
  const get = (remoteAddress: string, headers: Record<string, string> = {}) =>
    app.inject({ url: "/api/credentials", remoteAddress, headers });

  delete process.env.ALLOW_OPEN_CREDENTIALS;
  assert.equal((await get("192.168.1.9")).statusCode, 401);
  assert.equal((await get("203.0.113.9")).statusCode, 401);
  assert.equal((await get("127.0.0.1")).statusCode, 200);
  assert.equal((await get("127.0.0.1", { "x-forwarded-for": "203.0.113.9" })).statusCode, 401);
  const denied = await get("192.168.1.9");
  assert.match(denied.json().error, /access code/);

  process.env.ALLOW_OPEN_CREDENTIALS = "1";
  assert.equal((await get("192.168.1.9")).statusCode, 200);
  delete process.env.ALLOW_OPEN_CREDENTIALS;
  await app.close();
});

test("access codes in /dash paths and query strings stay out of request logs", () => {
  assert.equal(redactUrl("/dash/SECRET1/chan/seg.m4s"), "/dash/[redacted]/chan/seg.m4s");
  assert.equal(redactUrl("/live/1.m3u8?ts=1&code=SECRET1"), "/live/1.m3u8?ts=1&code=[redacted]");
});
