import { createServer } from "node:https";
import { createHash, randomBytes } from "node:crypto";
import { EventEmitter } from "node:events";
import { chmod, mkdir, readFile, writeFile } from "node:fs/promises";
import { once } from "node:events";
import { join, resolve } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import { execFileSync } from "node:child_process";
import { getCACertificates, setDefaultCACertificates } from "node:tls";

const [, , stateDirectoryArg, oplLinkDirectoryArg] = process.argv;
if (!stateDirectoryArg || !oplLinkDirectoryArg) {
  throw new Error("Usage: node fixtures/live/host-relay.mjs STATE_DIRECTORY OPL_LINK_DIRECTORY");
}
const stateDirectory = resolve(stateDirectoryArg);
const oplLinkDirectory = resolve(oplLinkDirectoryArg);
await mkdir(stateDirectory, { recursive: true, mode: 0o700 });
await chmod(stateDirectory, 0o700);
const servicePackage = join(oplLinkDirectory, "service/package.json");
const hostPackage = join(oplLinkDirectory, "host/package.json");
await readFile(servicePackage);
await readFile(hostPackage);
for (const [directory, logName] of [["host", "host-build.log"], ["service", "service-build.log"]]) {
  const { spawnSync } = await import("node:child_process");
  const log = join(stateDirectory, logName);
  const result = spawnSync("npm", ["run", "build"], { cwd: join(oplLinkDirectory, directory), encoding: "utf8" });
  if (result.status !== 0) {
    await writeFile(log, (result.stdout ?? "") + (result.stderr ?? ""), { mode: 0o600 });
    throw new Error(`The ${directory} fixture build failed. See ${log}`);
  }
}

const certificateKeyFile = join(stateDirectory, "relay-key.pem");
const certificateFile = join(stateDirectory, "relay-cert.pem");
execFileSync("openssl", [
  "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "1",
  "-subj", "/CN=link.medopl.com",
  "-addext", "subjectAltName=DNS:link.medopl.com,IP:127.0.0.1",
  "-keyout", certificateKeyFile, "-out", certificateFile,
], { stdio: "ignore" });
const [key, certificate] = await Promise.all([
  readFile(certificateKeyFile),
  readFile(certificateFile, "utf8"),
]);
const previousCertificates = getCACertificates("default");
setDefaultCACertificates([...previousCertificates, certificate]);

const serviceModule = await import(pathToFileURL(join(oplLinkDirectory, "service/dist/relay.mjs")));
const hostSource = join(oplLinkDirectory, "host/dist");
const [
  { createLinkCompanion },
  { createLinkInternet },
  { MultiHarnessRouter },
  { AntigravityDesktopAdapter },
] = await Promise.all([
  import(pathToFileURL(join(hostSource, "companion.js"))),
  import(pathToFileURL(join(hostSource, "internet.js"))),
  import(pathToFileURL(join(hostSource, "router.js"))),
  import(pathToFileURL(join(hostSource, "adapters/antigravity-desktop.js"))),
]);

const hostDirectory = join(stateDirectory, "host");
const serviceDirectory = join(stateDirectory, "relay");
const antigravityHome = join(stateDirectory, "antigravity");
const hostName = "OPL Link Android live fixture";
const accountToken = "fixture-account-token-never-used-outside-this-process";
const accountScopeId = 424242;
const deviceIdentity = "00000000-0000-4000-8000-000000000042";
const question = "Android relay integration read-only question";
const answer = "Android relay integration read-only answer";
const sessionId = "android-relay-fixture";
const uploadThreadId = "android-upload-fixture";
const uploadWorkspace = join(stateDirectory, "upload-workspace");
await mkdir(uploadWorkspace, { recursive: true, mode: 0o700 });
const downloadFileName = "multi-range.bin";
const downloadBytes = Buffer.alloc(1_100_000);
for (let index = 0; index < downloadBytes.length; index++) downloadBytes[index] = (index * 17 + 23) & 0xff;
await writeFile(join(uploadWorkspace, downloadFileName), downloadBytes, { mode: 0o600 });
const downloadSha256 = createHash("sha256").update(downloadBytes).digest("hex");
const transcriptPath = join(antigravityHome, "brain", sessionId, ".system_generated", "logs", "transcript.jsonl");
await mkdir(join(transcriptPath, ".."), { recursive: true });
await writeFile(transcriptPath, [
  { step_index: 1, type: "USER_INPUT", content: question, cwd: stateDirectory, created_at: Date.now() },
  { step_index: 2, type: "PLANNER_RESPONSE", content: answer, status: "DONE", created_at: Date.now() },
].map(value => JSON.stringify(value)).join("\n") + "\n", { mode: 0o600 });

const tlsListener = createServer({ key, cert: certificate });
tlsListener.listen(0, "127.0.0.1");
await once(tlsListener, "listening");
const address = tlsListener.address();
if (!address || typeof address === "string") throw new Error("TLS fixture did not bind to a TCP port");
const port = address.port;
const origin = `https://127.0.0.1:${port}`;

const accountIdentity = {
  id: accountScopeId,
  email: "android-fixture@example.test",
  status: "active",
  role: "user",
};
const relay = serviceModule.createRelayService({
  publicOrigin: origin,
  gatewayOrigin: "https://gateway.fixture.invalid",
  allowInsecureLoopbackForTests: true,
  dataDir: serviceDirectory,
  serverSecret: randomBytes(32),
  logLevel: "silent",
  gatewayFetch: async (url, init) => {
    if (url !== "https://gateway.fixture.invalid/api/v1/auth/me" ||
        new Headers(init.headers).get("authorization") !== `Bearer ${accountToken}`) {
      return new Response("{}", { status: 401 });
    }
    return Response.json({ code: 0, data: accountIdentity });
  },
});
tlsListener.on("request", (...args) => relay.server.emit("request", ...args));
tlsListener.on("upgrade", (...args) => relay.server.emit("upgrade", ...args));

const adapter = new AntigravityDesktopAdapter({ home: antigravityHome });
await adapter.start();
const uploadHarness = new class extends EventEmitter {
  descriptor() {
    return {
      id: "android-upload-fixture",
      kind: "codex",
      name: "Isolated attachment verification",
      mode: "readwrite",
      online: true,
      capabilities: ["listThreads", "readThread", "startTurn", "listThreadWorkspace", "readThreadWorkspaceFile", "download"],
    };
  }
  async start() {}
  async stop() {}
  async listThreads() { return { data: [this.thread()] }; }
  async readThread(threadId) {
    if (threadId !== uploadThreadId) throw new Error("Fixture thread not found");
    return this.thread();
  }
  thread() {
    return {
      id: uploadThreadId,
      name: "Isolated attachment verification",
      preview: "",
      cwd: uploadWorkspace,
      workspace: uploadWorkspace,
      createdAt: Date.now(),
      updatedAt: Date.now(),
      archived: false,
      status: { type: "idle" },
      turns: [],
    };
  }
  async startTurn(input) {
    if (input.threadId !== uploadThreadId || !input.prompt) throw new Error("Unexpected fixture turn");
    const stagedAttachments = await Promise.all((input.inputs ?? []).map(async item => {
      if (item.type !== "mention" || typeof item.path !== "string") throw new Error("Expected a staged file mention");
      const bytes = await readFile(item.path);
      return {
        name: item.name,
        bytes: bytes.length,
        sha256: createHash("sha256").update(bytes).digest("hex"),
      };
    }));
    return {
      threadId: uploadThreadId,
      turnId: "isolated-upload-turn",
      accepted: true,
      fixtureStagedAttachments: stagedAttachments,
    };
  }
};
const router = new MultiHarnessRouter([adapter, uploadHarness], stateDirectory);
let companion;
const internet = await createLinkInternet({
  dataDir: hostDirectory,
  origin,
  hostName,
  rtcFactoryProvider: async () => undefined,
  handle: (...args) => companion.handle(...args),
});
companion = await createLinkCompanion({
  hostCore: router,
  dataDir: hostDirectory,
  internet,
  hostName,
  heartbeatMs: 100,
});

const identity = JSON.parse(await readFile(join(hostDirectory, "remote/device.json"), "utf8"));
const registration = await fetch(origin + "/api/v1/devices/register", {
  method: "POST",
  headers: { authorization: `Bearer ${accountToken}`, "content-type": "application/json" },
  body: JSON.stringify({
    v: 1,
    device: {
      deviceId: identity.deviceId,
      name: hostName,
      identityKey: identity.publicKey,
      role: "host",
      platform: "android-test-fixture",
      clientVersion: "0.1.0",
    },
  }),
});
if (!registration.ok) {
  const errorCode = await registration.text();
  throw new Error(`Could not register the isolated fixture Host (${registration.status}): ${errorCode}`);
}
const credentials = await registration.json();
await writeFile(join(hostDirectory, "link-host-credentials.json"), JSON.stringify({
  ...credentials,
  schema: "opl_link_remote_credentials.v1",
  role: "host",
  deviceId: identity.deviceId,
  identityKey: identity.publicKey,
}), { mode: 0o600 });
await internet.start();

const readyUntil = Date.now() + 15_000;
while (internet.status().status !== "ready" && Date.now() < readyUntil) {
  await new Promise(resolve => setTimeout(resolve, 100));
}
if (internet.status().status !== "ready") throw new Error("Isolated OPL Link Host did not connect to its Relay");
const pairing = await companion.createPairing();
const pairingLink = new URL(pairing.pairingURL);
const fixture = {
  relayPort: port,
  relayOrigin: `https://link.medopl.com:${port}`,
  enrollmentOrigin: origin,
  certificatePem: certificate,
  scope: pairingLink.searchParams.get("accountScope"),
  hostId: pairingLink.searchParams.get("hostDeviceId"),
  hostKey: pairingLink.searchParams.get("hostIdentityKey"),
  enrollmentToken: pairingLink.searchParams.get("enrollmentToken"),
  code: pairingLink.searchParams.get("code"),
  transcriptPath,
  sessionId,
  uploadThreadId,
  downloadFileName,
  downloadFileSize: downloadBytes.length,
  downloadSha256,
  question,
  answer,
};
await writeFile(join(stateDirectory, "android-fixture.json"), JSON.stringify(fixture), { mode: 0o600 });
await writeFile(join(stateDirectory, "ready"), JSON.stringify({ relayPort: port }), { mode: 0o600 });
console.log(JSON.stringify({ ready: true, relayPort: port, stateDirectory }));

let closing;
async function close() {
  if (closing) return closing;
  closing = (async () => {
    await internet.close().catch(() => {});
    await companion.close().catch(() => {});
    await adapter.stop().catch(() => {});
    await relay.close().catch(() => {});
    setDefaultCACertificates(previousCertificates);
    await new Promise(resolve => tlsListener.close(() => resolve()));
  })();
  return closing;
}
process.once("SIGINT", () => { void close().finally(() => process.exit()); });
process.once("SIGTERM", () => { void close().finally(() => process.exit()); });
await new Promise(() => {});
