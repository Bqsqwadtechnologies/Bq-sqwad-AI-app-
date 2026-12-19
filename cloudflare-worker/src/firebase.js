const FIRESTORE_BASE = "https://firestore.googleapis.com/v1";
const TOKEN_URL = "https://oauth2.googleapis.com/token";
const IDENTITY_LOOKUP = "https://identitytoolkit.googleapis.com/v1/accounts:lookup";

let accessTokenCache = { token: null, exp: 0 };

function b64url(input) {
  const bytes = input instanceof ArrayBuffer ? new Uint8Array(input) : new TextEncoder().encode(input);
  let binary = "";
  for (let i = 0; i < bytes.length; i += 0x8000) binary += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function pemToBytes(pem) {
  const base64 = pem.replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\s/g, "");
  const binary = atob(base64);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < bytes.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

export function configureFirebaseEnv(env) {
  globalThis.__bqEnv = env;
}

function env(name) {
  const value = globalThis.__bqEnv?.[name];
  if (!value) throw new Error(name + " is not configured");
  return value;
}

async function googleAccessToken() {
  const now = Math.floor(Date.now() / 1000);
  if (accessTokenCache.token && accessTokenCache.exp > now + 60) return accessTokenCache.token;
  const account = JSON.parse(env("BQ_FIREBASE_SERVICE_ACCOUNT_JSON"));
  const header = b64url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claim = b64url(JSON.stringify({
    iss: account.client_email,
    scope: "https://www.googleapis.com/auth/datastore https://www.googleapis.com/auth/identitytoolkit https://www.googleapis.com/auth/devstorage.read_write",
    aud: TOKEN_URL,
    iat: now,
    exp: now + 3600
  }));
  const unsigned = header + "." + claim;
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToBytes(account.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    key,
    new TextEncoder().encode(unsigned)
  );
  const assertion = unsigned + "." + b64url(signature);
  const response = await fetch(TOKEN_URL, {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion
    })
  });
  const body = await response.json();
  if (!response.ok || !body.access_token) throw new Error("Firebase service access token unavailable");
  accessTokenCache = { token: body.access_token, exp: now + Number(body.expires_in || 3600) };
  return body.access_token;
}


/** Upload private generated media using the Worker service account, never client rules. */
export async function uploadFirebaseStorageObject(objectPath, bytes, contentType = "image/png") {
  const account = JSON.parse(env("BQ_FIREBASE_SERVICE_ACCOUNT_JSON"));
  const bucket = String(globalThis.__bqEnv?.BQ_FIREBASE_STORAGE_BUCKET || "bqsqwadai.firebasestorage.app");
  let path = String(objectPath || "");
  while (path.startsWith("/")) path = path.slice(1);
  if (!path || path.includes("..") || !(bytes instanceof Uint8Array)) throw new Error("storage_upload_invalid_input");
  const token = await googleAccessToken();
  const downloadToken = crypto.randomUUID();
  const boundary = "bqstorage" + crypto.randomUUID().replace(/-/g, "");
  const metadata = JSON.stringify({
    name: path,
    contentType: String(contentType || "application/octet-stream"),
    metadata: { firebaseStorageDownloadTokens: downloadToken }
  });
  const prefix = new TextEncoder().encode(
    "--" + boundary + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" +
    metadata + "\r\n--" + boundary + "\r\nContent-Type: " +
    String(contentType || "application/octet-stream") + "\r\n\r\n"
  );
  const suffix = new TextEncoder().encode("\r\n--" + boundary + "--");
  const body = new Uint8Array(prefix.length + bytes.length + suffix.length);
  body.set(prefix, 0);
  body.set(bytes, prefix.length);
  body.set(suffix, prefix.length + bytes.length);
  const response = await fetch(
    "https://storage.googleapis.com/upload/storage/v1/b/" + encodeURIComponent(bucket) +
      "/o?uploadType=multipart&name=" + encodeURIComponent(path),
    {
      method: "POST",
      headers: {
        authorization: "Bearer " + token,
        "content-type": "multipart/related; boundary=" + boundary
      },
      body
    }
  );
  if (!response.ok) {
    // Do not include response bodies, service-account data, or object tokens in errors/logs.
    throw new Error("firebase_storage_upload_failed_" + response.status);
  }
  return {
    bucket,
    path,
    url: "https://firebasestorage.googleapis.com/v0/b/" + encodeURIComponent(bucket) +
      "/o/" + encodeURIComponent(path) + "?alt=media&token=" + encodeURIComponent(downloadToken)
  };
}



/** Upload generated media to a private Lovable Cloud bucket. */
export async function uploadSupabaseStorageObject(bucket, objectPath, bytes, contentType = "image/png") {
  const allowed = new Set(["photo", "files", "documents", "ai-training"]);
  const path = String(objectPath || "");
  const segments = path.split("/");
  if (!allowed.has(String(bucket)) || !(bytes instanceof Uint8Array) ||
      bytes.byteLength < 1 || bytes.byteLength > 20 * 1024 * 1024 ||
      segments.length < 5 || segments[0] !== "users" ||
      segments.some(part => !part || part === "." || part === ".." || /[\\\\\u0000-\u001f]/.test(part))) {
    throw new Error("private_media_invalid_input");
  }
  const base = String(globalThis.__bqEnv?.SUPABASE_URL || "").replace(/\/+$/, "");
  const key = String(globalThis.__bqEnv?.SUPABASE_SERVICE_ROLE_KEY || "");
  if (!base || !key) throw new Error("private_media_storage_not_configured");
  const url = base + "/storage/v1/object/" + encodeURIComponent(bucket) + "/" +
    segments.map(encodeURIComponent).join("/");
  const response = await fetch(url, {
    method: "POST",
    headers: {
      authorization: "Bearer " + key,
      apikey: key,
      "content-type": String(contentType || "application/octet-stream"),
      "x-upsert": "false"
    },
    body: bytes
  });
  if (!response.ok) throw new Error("private_media_upload_failed_" + response.status);

  const signedResponse = await fetch(base + "/storage/v1/object/sign/" +
    encodeURIComponent(bucket) + "/" + segments.map(encodeURIComponent).join("/"), {
    method: "POST",
    headers: { authorization: "Bearer " + key, apikey: key, "content-type": "application/json" },
    body: JSON.stringify({ expiresIn: 3600 })
  });
  const signed = await signedResponse.json().catch(() => ({}));
  if (!signedResponse.ok || !signed.signedURL) {
    await fetch(url, { method: "DELETE", headers: { authorization: "Bearer " + key, apikey: key } }).catch(() => {});
    throw new Error("private_media_sign_failed_" + signedResponse.status);
  }
  const signedUrl = String(signed.signedURL).startsWith("http")
    ? String(signed.signedURL)
    : base + String(signed.signedURL);
  return { bucket: String(bucket), path, signedUrl, expiresIn: 3600 };
}

export async function deleteSupabaseStorageObject(bucket, objectPath) {
  const allowed = new Set(["photo", "files", "documents", "ai-training"]);
  if (!allowed.has(String(bucket))) return;
  const base = String(globalThis.__bqEnv?.SUPABASE_URL || "").replace(/\/+$/, "");
  const key = String(globalThis.__bqEnv?.SUPABASE_SERVICE_ROLE_KEY || "");
  if (!base || !key) return;
  const path = String(objectPath || "").split("/").map(encodeURIComponent).join("/");
  await fetch(base + "/storage/v1/object/" + encodeURIComponent(bucket) + "/" + path, {
    method: "DELETE", headers: { authorization: "Bearer " + key, apikey: key }
  });
}


/** Issue a short-lived read URL for an already persisted private media object. */
export async function createSupabaseStorageSignedReadUrl(bucket, objectPath, expiresIn = 3600) {
  const allowed = new Set(["photo", "files", "documents", "ai-training"]);
  const segments = String(objectPath || "").split("/");
  if (!allowed.has(String(bucket)) || segments.length < 5 || segments[0] !== "users" ||
      segments.some(part => !part || part === "." || part === ".." || /[\\\\\u0000-\u001f]/.test(part))) {
    throw new Error("private_media_invalid_path");
  }
  const base = String(globalThis.__bqEnv?.SUPABASE_URL || "").replace(/\/+$/, "");
  const key = String(globalThis.__bqEnv?.SUPABASE_SERVICE_ROLE_KEY || "");
  if (!base || !key) throw new Error("private_media_storage_not_configured");
  const response = await fetch(base + "/storage/v1/object/sign/" +
    encodeURIComponent(bucket) + "/" + segments.map(encodeURIComponent).join("/"), {
    method: "POST",
    headers: { authorization: "Bearer " + key, apikey: key, "content-type": "application/json" },
    body: JSON.stringify({ expiresIn: Math.max(60, Math.min(3600, Number(expiresIn) || 3600)) })
  });
  const body = await response.json().catch(() => ({}));
  if (!response.ok || !body.signedURL) throw new Error("private_media_sign_failed_" + response.status);
  const signedUrl = String(body.signedURL);
  return signedUrl.startsWith("http") ? signedUrl : base + signedUrl;
}

/** Delete every object under a user's generated-media prefix during account removal. */
export async function deleteFirebaseStoragePrefix(prefix) {
  const bucket = String(globalThis.__bqEnv?.BQ_FIREBASE_STORAGE_BUCKET || "bqsqwadai.firebasestorage.app");
  const token = await googleAccessToken();
  let pageToken = "";
  let removed = 0;
  do {
    const params = new URLSearchParams({ prefix: String(prefix || "").replace(/^\/+/, ""), maxResults: "1000" });
    if (pageToken) params.set("pageToken", pageToken);
    const response = await fetch(
      "https://storage.googleapis.com/storage/v1/b/" + encodeURIComponent(bucket) + "/o?" + params.toString(),
      { headers: { authorization: "Bearer " + token } }
    );
    if (!response.ok) throw new Error("firebase_storage_list_failed_" + response.status);
    const page = await response.json();
    for (const object of Array.isArray(page.items) ? page.items : []) {
      const deleted = await fetch(
        "https://storage.googleapis.com/storage/v1/b/" + encodeURIComponent(bucket) +
          "/o/" + encodeURIComponent(String(object.name || "")),
        { method: "DELETE", headers: { authorization: "Bearer " + token } }
      );
      if (!deleted.ok && deleted.status !== 404) throw new Error("firebase_storage_delete_failed_" + deleted.status);
      removed += 1;
    }
    pageToken = String(page.nextPageToken || "");
  } while (pageToken);
  return { removed };
}

export async function deleteFirebaseAuthUser(uid) {
  const token = await googleAccessToken();
  const response = await fetch(
    "https://identitytoolkit.googleapis.com/v1/projects/" + encodeURIComponent(projectId()) + "/accounts:delete",
    {
      method: "POST",
      headers: { authorization: "Bearer " + token, "content-type": "application/json" },
      body: JSON.stringify({ localId: String(uid || "") })
    }
  );
  const body = await response.json().catch(() => ({}));
  if (!response.ok) {
    const message = String(body.error?.message || "Firebase Auth account deletion failed");
    if (/USER_NOT_FOUND|user not found/i.test(message)) return { ok: true, alreadyDeleted: true };
    throw new Error(message);
  }
  return { ok: true };
}

/**
 * Account-status reads are cached per Worker instance for 60 seconds so every
 * request does not cost a Firestore read. Deletion still blocks access within
 * a minute (Firebase also revokes the account's tokens on deletion).
 */
const ACCOUNT_STATUS_TTL_MS = 60_000;
const accountStatusCache = new Map();
async function readAccountStatus(uid) {
  const now = Date.now();
  const hit = accountStatusCache.get(uid);
  if (hit && hit.until > now) return hit.value;
  const value = await firestoreGet("userAccountStatus/" + uid);
  if (accountStatusCache.size > 5000) accountStatusCache.clear();
  accountStatusCache.set(uid, { value, until: now + ACCOUNT_STATUS_TTL_MS });
  return value;
}

export async function verifyFirebaseUser(request) {
  const authorization = request.headers.get("authorization") || "";
  if (!authorization.startsWith("Bearer ")) throw new Error("Authentication required");
  const idToken = authorization.slice(7).trim();
  if (!idToken) throw new Error("Authentication required");
  // Firebase Web API keys are client identifiers, not authentication secrets.
  // Keep the configured Worker secret when present, but use the project's verified
  // Android/Web Firebase key as a safe fallback so the Worker never fails with
  // "FIREBASE_WEB_API_KEY is not configured" when the secret was not provisioned.
  const apiKey = globalThis.__bqEnv?.FIREBASE_WEB_API_KEY || "AIzaSyBcbFDXG6IsKatj8DjpCOQjJJ4DHv536eo";
  const response = await fetch(IDENTITY_LOOKUP + "?key=" + encodeURIComponent(apiKey), {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ idToken })
  });
  const body = await response.json().catch(() => ({}));
  if (!response.ok || !body.users?.[0]?.localId) throw new Error("Invalid or expired authentication token");
  const user = body.users[0];
  const uid = String(user.localId);
  const accountStatus = await readAccountStatus(uid);
  if (
    accountStatus?.status === "deleting" ||
    accountStatus?.status === "deleted" ||
    Boolean(accountStatus?.authDeletionStartedAt)
  ) {
    throw Object.assign(new Error("account_unavailable"), { httpStatus: 403, safeError: "account_unavailable" });
  }
  let customAttributes = {};
  try { customAttributes = user.customAttributes ? JSON.parse(user.customAttributes) : {}; } catch { customAttributes = {}; }
  return {
    uid: String(user.localId),
    email: user.email ? String(user.email) : null,
    emailVerified: user.emailVerified === true,
    createdAt: user.createdAt ? String(user.createdAt) : null,
    customAttributes
  };
}

function projectId() {
  return JSON.parse(env("BQ_FIREBASE_SERVICE_ACCOUNT_JSON")).project_id;
}

function docUrl(path) {
  return FIRESTORE_BASE + "/projects/" + encodeURIComponent(projectId()) +
    "/databases/(default)/documents/" + path.split("/").map(encodeURIComponent).join("/");
}

function encodeValue(value) {
  if (value === null) return { nullValue: null };
  if (value === true || value === false) return { booleanValue: value };
  if (typeof value === "number") {
    return Number.isInteger(value) ? { integerValue: String(value) } : { doubleValue: value };
  }
  if (value instanceof Date) return { timestampValue: value.toISOString() };
  if (Array.isArray(value)) return { arrayValue: { values: value.map(encodeValue) } };
  if (typeof value === "object") {
    const fields = {};
    for (const [k, v] of Object.entries(value)) fields[k] = encodeValue(v);
    return { mapValue: { fields } };
  }
  return { stringValue: String(value) };
}

function decodeValue(v) {
  if (!v) return null;
  if ("stringValue" in v) return v.stringValue;
  if ("integerValue" in v) return Number(v.integerValue);
  if ("doubleValue" in v) return Number(v.doubleValue);
  if ("booleanValue" in v) return v.booleanValue;
  if ("nullValue" in v) return null;
  if ("timestampValue" in v) return v.timestampValue;
  if ("referenceValue" in v) return v.referenceValue;
  if ("arrayValue" in v) return (v.arrayValue.values || []).map(decodeValue);
  if ("mapValue" in v) {
    const out = {};
    for (const [k, value] of Object.entries(v.mapValue.fields || {})) out[k] = decodeValue(value);
    return out;
  }
  return null;
}

export function decodeDocument(doc) {
  if (!doc) return null;
  const out = {};
  for (const [k, v] of Object.entries(doc.fields || {})) out[k] = decodeValue(v);
  out.__name = doc.name;
  out.__updateTime = doc.updateTime || null;
  return out;
}

async function firestoreFetch(url, options = {}) {
  const token = await googleAccessToken();
  const response = await fetch(url, {
    ...options,
    headers: {
      authorization: "Bearer " + token,
      "content-type": "application/json",
      ...(options.headers || {})
    }
  });
  const body = await response.json().catch(() => ({}));
  if (!response.ok) {
    const message = body.error?.message || "Firestore request failed";
    throw new Error(message);
  }
  return body;
}

export async function firestoreGet(path) {
  try {
    return decodeDocument(await firestoreFetch(docUrl(path)));
  } catch (error) {
    if (/NOT_FOUND|not found/i.test(error.message || "")) return null;
    throw error;
  }
}

export async function firestoreSet(path, data, merge = true) {
  const fields = {};
  for (const [k, v] of Object.entries(data || {})) fields[k] = encodeValue(v);
  const url = docUrl(path) + (merge ? "?updateMask.fieldPaths=" + Object.keys(fields).map(encodeURIComponent).join("&updateMask.fieldPaths=") : "");
  return decodeDocument(await firestoreFetch(url, {
    method: "PATCH",
    body: JSON.stringify({ fields })
  }));
}

export async function firestoreCreate(path, data) {
  const fields = {};
  for (const [k, v] of Object.entries(data || {})) fields[k] = encodeValue(v);
  const parts = path.split("/");
  const id = parts.pop();
  const collection = parts.join("/");
  const url = FIRESTORE_BASE + "/projects/" + encodeURIComponent(projectId()) + "/databases/(default)/documents/" +
    collection.split("/").map(encodeURIComponent).join("/") + "?documentId=" + encodeURIComponent(id);
  return decodeDocument(await firestoreFetch(url, { method: "POST", body: JSON.stringify({ fields }) }));
}

export function buildFirestoreCommitBody(writes, documentName) {
  const writeList = Array.isArray(writes) ? writes : (writes?.writes || []);
  return {
    writes: writeList.map(write => {
      const fields = Object.fromEntries(
        Object.entries(write.data || {}).map(([key, value]) => [key, encodeValue(value)])
      );
      const document = { name: documentName(write.path), fields };
      return {
        // Firestore REST Write has no `create` field. New documents use an
        // update with exists:false; this also preserves exclusive creation for
        // rate-limit windows, reservations, receipts and idempotency records.
        update: document,
        // An update without a mask replaces the entire Firestore document.
        // Mask every update so partial writes cannot erase omitted fields.
        updateMask: { fieldPaths: Object.keys(fields) },
        ...(write.create || write.exists === false
          ? { currentDocument: { exists: false } }
          : write.exists === true
            ? { currentDocument: { exists: true } }
            : write.updateTime
              ? { currentDocument: { updateTime: write.updateTime } }
              : {})
      };
    })
  };
}

export async function firestoreCommit(writes) {
  const body = buildFirestoreCommitBody(
    writes,
    path => docUrl(path).replace(FIRESTORE_BASE + "/", "")
  );
  const token = await googleAccessToken();
  const url = FIRESTORE_BASE + "/projects/" + encodeURIComponent(projectId()) + "/databases/(default)/documents:commit";
  const response = await fetch(url, {
    method: "POST",
    headers: { authorization: "Bearer " + token, "content-type": "application/json" },
    body: JSON.stringify(body)
  });
  const result = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(result.error?.message || "Firestore commit failed");
  return result;
}

export async function firestoreQuery(collection, {
  parent = null,
  filters = [],
  orderBy = null,
  limit = 100,
  offset = 0
} = {}) {
  const project = encodeURIComponent(projectId());
  let targetCollection = collection;
  let targetParent = parent;
  if (typeof targetCollection === "string" && targetCollection.includes("/")) {
    const parts = targetCollection.split("/").filter(Boolean);
    targetCollection = parts.pop();
    const subParent = parts.join("/");
    targetParent = targetParent ? targetParent + "/" + subParent : subParent;
  }
  const parentPath = targetParent ? "/" + targetParent.split("/").map(encodeURIComponent).join("/") : "";
  const url = FIRESTORE_BASE + "/projects/" + project + "/databases/(default)/documents" + parentPath + ":runQuery";
  const from = [{ collectionId: targetCollection }];
  const structuredQuery = { from };
  if (filters.length) {
    structuredQuery.where = filters.length === 1
      ? { fieldFilter: filters[0] }
      : { compositeFilter: { op: "AND", filters: filters.map(fieldFilter => ({ fieldFilter })) } };
  }
  if (orderBy) structuredQuery.orderBy = [{ field: { fieldPath: orderBy.field }, direction: orderBy.direction || "DESCENDING" }];
  if (limit) structuredQuery.limit = Math.min(100, Math.max(1, Number(limit) || 100));
  if (Number.isFinite(Number(offset)) && Number(offset) > 0) structuredQuery.offset = Math.max(0, Math.floor(Number(offset)));
  const token = await googleAccessToken();
  const response = await fetch(url, {
    method: "POST",
    headers: { authorization: "Bearer " + token, "content-type": "application/json" },
    body: JSON.stringify({ structuredQuery, parent: parent ? "projects/" + projectId() + "/databases/(default)/documents/" + parent.split("/").map(encodeURIComponent).join("/") : "projects/" + projectId() + "/databases/(default)/documents" })
  });
  const result = await response.json().catch(() => []);
  if (!response.ok) throw new Error(result.error?.message || "Firestore query failed");
  return (Array.isArray(result) ? result : []).filter(row => row.document).map(row => decodeDocument(row.document));
}

export async function firestoreQueryCollection(collection, parent = null) {
  const url = FIRESTORE_BASE + "/projects/" + encodeURIComponent(projectId()) + "/databases/(default)/documents/" + collection.split("/").map(encodeURIComponent).join("/");
  return firestoreFetch(url);
}

export async function firestoreDelete(path) {
  const token = await googleAccessToken();
  const response = await fetch(docUrl(path), { method: "DELETE", headers: { authorization: "Bearer " + token } });
  if (!response.ok && response.status !== 404) {
    const body = await response.json().catch(() => ({}));
    throw new Error(body.error?.message || "Firestore delete failed");
  }
  return { ok: true };
}
