// Offline API security fixture. This is a local JWKS server, not a login provider.
import { generateKeyPairSync, randomUUID, sign } from "node:crypto";
import { createServer } from "node:http";
import { mkdirSync, writeFileSync, unlinkSync } from "node:fs";
import { resolve } from "node:path";

const issuer = "http://127.0.0.1:18081";
const audience = "notifications-api";
const { privateKey, publicKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
const wrongKey = generateKeyPairSync("rsa", { modulusLength: 2048 }).privateKey;
const kid = "local-security-fixture-" + randomUUID();
const jwk = { ...publicKey.export({ format: "jwk" }), kid, use: "sig", alg: "RS256" };
const encode = (value) => Buffer.from(JSON.stringify(value)).toString("base64url");
const now = Math.floor(Date.now() / 1000);
function token(claims = {}, key = privateKey) {
  const header = encode({ alg: "RS256", typ: "JWT", kid });
  const payload = encode({ iss: issuer, aud: audience, sub: "local-test-user", iat: now - 600,
    nbf: now - 600, exp: now + 3600, organization_id: "organization-a",
    scope: "notifications:read notifications:write", ...claims });
  const message = `${header}.${payload}`;
  return `${message}.${sign("RSA-SHA256", Buffer.from(message), key).toString("base64url")}`;
}
const directory = resolve(".local-validation");
mkdirSync(directory, { recursive: true });
const file = resolve(directory, "security-jwt-fixture.json");
writeFileSync(file, JSON.stringify({
  issuer, audience,
  writer: token(), reader: token({ scope: "notifications:read" }), writeOnly: token({ scope: "notifications:write" }),
  other: token({ organization_id: "organization-b" }), scopeless: token({ scope: "" }),
  expired: token({ exp: now - 120 }), future: token({ nbf: now + 3600, exp: now + 7200 }),
  wrongAudience: token({ aud: "another-api" }), wrongIssuer: token({ iss: `${issuer}/different` }),
  wrongSignature: token({}, wrongKey), missingOrganization: token({ organization_id: null }),
  reservedOrganization: token({ organization_id: "legacy-unassigned" }),
}), { mode: 0o600, flag: "wx" });
const server = createServer((request, response) => {
  const documents = {
    "/.well-known/openid-configuration": { issuer, jwks_uri: `${issuer}/jwks`,
      subject_types_supported: ["public"], id_token_signing_alg_values_supported: ["RS256"] },
    "/jwks": { keys: [jwk] },
  };
  const document = Object.hasOwn(documents, request.url) ? documents[request.url] : undefined;
  response.writeHead(document ? 200 : 404, { "Content-Type": "application/json", "Cache-Control": "no-store" });
  response.end(JSON.stringify(document ?? { error: "Not found" }));
});
server.listen(18081, "127.0.0.1", () => {
  process.stdout.write("Local JWT fixture listening on loopback. Ephemeral tokens are in .local-validation/security-jwt-fixture.json.\n");
});
function stop() {
  try { unlinkSync(file); } catch { /* The fixture may already have been removed. */ }
  server.close(() => process.exit(0));
}
process.on("SIGINT", stop);
process.on("SIGTERM", stop);
server.on("error", (error) => {
  try { unlinkSync(file); } catch { /* Remove only this process's generated fixture. */ }
  process.stderr.write(`Local JWT fixture could not start: ${error.code}\n`);
  process.exitCode = 1;
});
