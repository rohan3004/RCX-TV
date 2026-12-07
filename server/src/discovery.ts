import fs from "node:fs";
import http from "node:http";
import path from "node:path";
import os from "node:os";
import { config } from "./config";

/**
 * LAN discovery: the app checks every address on its home network for this port and lists the RCX-TV
 * servers that answer (the light router server answers the same way). Plain HTTP on a fixed port so
 * it works with ordinary Docker port mapping, unlike multicast.
 */
/** Discovery paths and the `app` value each one answers with. The `jtv-server` ones are the pre-rename names,
 *  still served for one release so apps built before the rename keep finding this server. */
export const DISCOVERY_PATHS = { "/rcx-server": "rcx-server", "/jtv-server": "jtv-server" } as const;

/** The discovery answer: also served on the main port, so the app can check a typed address. */
export function discoveryInfo(path: keyof typeof DISCOVERY_PATHS = "/rcx-server"): string {
  return JSON.stringify({
    app: DISCOVERY_PATHS[path],
    kind: "full",
    name: config.serverName || os.hostname(),
    port: config.publicPort,
    https: false,
    version: serverVersion,
  });
}

const serverVersion = (() => {
  try { return JSON.parse(fs.readFileSync(path.resolve(__dirname, "..", "package.json"), "utf8")).version as string; }
  catch { return ""; }
})();

export function startDiscovery(): http.Server | null {
  // One port does everything by default: the main listener already answers /rcx-server and /jtv-server.
  if (!config.discoveryPort || config.discoveryPort === config.port) return null;
  const server = http.createServer((req, res) => {
    const path = req.url?.split("?")[0] as keyof typeof DISCOVERY_PATHS | undefined;
    if (req.method === "GET" && path && Object.prototype.hasOwnProperty.call(DISCOVERY_PATHS, path)) {
      res.writeHead(200, { "Content-Type": "application/json", "Cache-Control": "no-store" });
      res.end(discoveryInfo(path));
    } else {
      res.writeHead(404).end();
    }
  });
  server.on("error", (err) => console.warn("Discovery port not started:", err.message));
  server.listen(config.discoveryPort, config.host, () =>
    console.log(`RCX-TV discovery   → :${config.discoveryPort}/rcx-server (and the old /jtv-server)`),
  );
  return server;
}
