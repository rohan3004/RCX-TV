import { timingSafeEqual } from "node:crypto";
import type { FastifyReply, FastifyRequest } from "fastify";
import { envServerToken, isAuthEnabled, isDashboardLocked } from "../store/settings";
import { credentialsOpenAllowed } from "../config";
import { hasCode } from "../store/db";

/** In-memory admin sessions (reset on restart — fine for a single self-hosted instance). */
export const sessions = new Set<string>();

export function safeEqual(a: string, b: string): boolean {
  const ab = Buffer.from(a);
  const bb = Buffer.from(b);
  if (ab.length !== bb.length) return false;
  return timingSafeEqual(ab, bb);
}

/** Guards the admin dashboard + web-player endpoints (browser session cookie). Open when the dashboard
 *  isn't locked. A MASTER_KEY locks it even when the TV endpoints are open. */
export function requireAdmin(req: FastifyRequest, reply: FastifyReply, done: () => void) {
  if (!isDashboardLocked()) return done();
  const sid = (req.cookies as Record<string, string | undefined>)?.admin_session;
  if (!sid || !sessions.has(sid)) {
    reply.code(401).send({ error: "Not authenticated" });
    return;
  }
  done();
}

const LOOPBACK = /^(127\.|::1$|::ffff:127\.)/;

/**
 * What to do with a credentials request (pure, for tests). With an access code configured the normal bearer
 * check applies ("check"). With none configured the endpoint is closed ("deny") unless the operator opted
 * out with ALLOW_OPEN_CREDENTIALS=1, or the request really comes from this machine: a loopback socket and no
 * forwarding header (a reverse proxy on localhost would otherwise make every internet client look local).
 */
export function credentialsDecision(o: {
  authEnabled: boolean;
  allowOpen: boolean;
  socketAddress: string | undefined;
  forwarded: boolean;
}): "check" | "allow" | "deny" {
  if (o.authEnabled) return "check";
  if (o.allowOpen) return "allow";
  if (o.socketAddress && LOOPBACK.test(o.socketAddress) && !o.forwarded) return "allow";
  return "deny";
}

/**
 * Guards the endpoints that hand out Jio credentials (/api/credentials, /api/refresh). Unlike
 * [requireServerToken] it does not fall open when no access code exists yet.
 */
export function requireCredentialsAccess(req: FastifyRequest, reply: FastifyReply, done: () => void) {
  const h = req.headers;
  const d = credentialsDecision({
    authEnabled: isAuthEnabled(),
    allowOpen: credentialsOpenAllowed(process.env),
    socketAddress: req.socket?.remoteAddress,
    forwarded: !!(h["x-forwarded-for"] || h["forwarded"] || h["cf-connecting-ip"] || h["x-real-ip"]),
  });
  if (d === "check") return requireServerToken(req, reply, done);
  if (d === "allow") return done();
  reply.code(401).send({
    error: "No access code is set up on this server, so credentials are not handed out. Create an access code in the web dashboard (or set ALLOW_OPEN_CREDENTIALS=1 on a trusted home network).",
  });
}

/** Guards the machine endpoint the TVs use to pull credentials. Open when auth is off; otherwise a
 *  valid access code (any of the named codes) or the optional env token is required. */
export function requireServerToken(req: FastifyRequest, reply: FastifyReply, done: () => void) {
  if (!isAuthEnabled()) return done();
  const header = req.headers["authorization"] ?? "";
  const token = (header.startsWith("Bearer ") ? header.slice(7) : "").trim();
  const env = envServerToken();
  const ok = (env && safeEqual(token, env)) || hasCode(token) || hasCode(token.toUpperCase());
  if (!ok) {
    reply.code(401).send({ error: "Invalid access code" });
    return;
  }
  done();
}
