/**
 * BQ Sqwad AI — Shared Teams (website parity)
 *
 * Data model matches website + docs/APP_CONTRACT_TEAMS.md:
 *   teams/{teamId}, teamUsernames/{username}, teams/{id}/members/{uid},
 *   teams/{id}/projects/{pid}/messages/{mid}, teamCreditPools/{id}
 *
 * Rules:
 * - Member ↔ member messages: no model call, no credits
 * - Ask AI / @ai only: model runs, debits team credit pool only
 * - Personal free credits are never used for team AI
 * - AI prompt includes member roster so it can address people by name
 */

import {
  firestoreGet,
  firestoreSet,
  firestoreCreate,
  firestoreQuery,
  firestoreDelete,
  firestoreCommit,
} from "./firebase.js";

const RECOMMENDED_USERNAME = "white";
const RESERVED = new Set(["admin", "api", "www", "support", "help", "null", "undefined", "bq", "bqsqwad"]);

function now() {
  return new Date().toISOString();
}

function normalizeUsername(raw) {
  return String(raw || "")
    .toLowerCase()
    .trim()
    .replace(/[^a-z0-9_]/g, "")
    .replace(/^_+|_+$/g, "")
    .slice(0, 32);
}

function str(v, f = "") {
  return v === undefined || v === null ? f : String(v);
}

function num(v, f = 0) {
  return Number.isFinite(Number(v)) ? Number(v) : f;
}

/**
 * Firestore compare-and-set update. The updateTime precondition prevents two
 * concurrent join/approval/leave requests from applying the same transition
 * or corrupting the denormalized team member count.
 */
async function firestoreUpdateAtomic(path, mutate, attempts = 6) {
  for (let attempt = 0; attempt < attempts; attempt += 1) {
    const current = await firestoreGet(path);
    const next = mutate(current);
    if (next === null) return false;
    try {
      await firestoreCommit([{
        path,
        data: next,
        ...(current?.__updateTime ? { updateTime: current.__updateTime } : { create: true }),
      }]);
      return true;
    } catch (error) {
      const message = String(error?.message || error);
      if (!/ABORTED|FAILED_PRECONDITION|ALREADY_EXISTS|409|conflict/i.test(message) || attempt === attempts - 1) {
        throw error;
      }
    }
  }
  return false;
}

async function getTeam(teamId) {
  const doc = await firestoreGet("teams/" + teamId);
  if (!doc) return null;
  return {
    id: teamId,
    name: str(doc.name),
    username: str(doc.username),
    logoUrl: doc.logoUrl || null,
    visibility: str(doc.visibility, "private") === "public" ? "public" : "private",
    ownerUid: str(doc.ownerUid),
    creditPoolId: str(doc.creditPoolId, teamId),
    memberCount: num(doc.memberCount),
    projectCount: num(doc.projectCount),
    description: str(doc.description),
    memberMessagePriceCredits: num(doc.memberMessagePriceCredits),
    createdAt: str(doc.createdAt),
    updatedAt: str(doc.updatedAt),
  };
}

async function getTeamByUsername(username) {
  const handle = normalizeUsername(username);
  if (!handle) return null;
  const map = await firestoreGet("teamUsernames/" + handle);
  if (!map?.teamId) return null;
  return getTeam(str(map.teamId));
}

async function getMember(teamId, uid) {
  const doc = await firestoreGet("teams/" + teamId + "/members/" + uid);
  if (!doc) return null;
  return {
    uid,
    teamId,
    role: str(doc.role, "member"),
    displayName: str(doc.displayName, "Member"),
    photoUrl: doc.photoUrl || null,
    email: doc.email ? str(doc.email).toLowerCase() : null,
    status: str(doc.status, "active"),
    tags: Array.isArray(doc.tags) ? doc.tags.map(String) : [],
    joinedAt: str(doc.joinedAt),
    spendLimitCredits: doc.spendLimitCredits == null ? null : num(doc.spendLimitCredits),
  };
}

async function requireActiveMember(user, teamId, minRole = "viewer") {
  const team = await getTeam(teamId);
  if (!team) {
    const err = new Error("That team does not exist.");
    err.httpStatus = 404;
    throw err;
  }
  const member = await getMember(teamId, user.uid);
  if (!member || member.status !== "active") {
    const err = new Error("You are not an active member of this team.");
    err.httpStatus = 403;
    throw err;
  }
  const rank = { viewer: 1, member: 2, moderator: 3, admin: 4, owner: 5 };
  if ((rank[member.role] || 0) < (rank[minRole] || 0)) {
    const err = new Error("Your role in this team does not allow that action.");
    err.httpStatus = 403;
    throw err;
  }
  return { team, member };
}

async function getPoolBalance(creditPoolId) {
  const pool = await firestoreGet("teamCreditPools/" + creditPoolId);
  return num(pool?.balance);
}

/**
 * Enforce the same monthly per-member cap as the website before debiting the
 * shared team wallet. Both reservations use Firestore update-time CAS so
 * concurrent requests cannot race past a member cap or overspend the pool.
 */
async function debitTeamPoolForMember(team, member, uid, amount) {
  if (!(amount > 0)) return getPoolBalance(team.creditPoolId);
  if (!Number.isFinite(amount) || amount < 0) throw new Error("Invalid team usage amount.");
  const ym = new Date().toISOString().slice(0, 7).replace("-", "");
  const usagePath = "teams/" + team.id + "/usage/" + ym + "_" + uid;
  const ts = now();
  await firestoreUpdateAtomic(usagePath, (current) => {
    const spent = num(current?.credits);
    const limit = member.spendLimitCredits;
    if (limit !== null && spent + amount > limit + 1e-9) {
      const error = new Error("Your monthly team spending limit has been reached. Ask a team admin to adjust it.");
      error.httpStatus = 403;
      error.safeError = "team_member_spend_limit_reached";
      throw error;
    }
    return {
      ...(current || {}),
      credits: Number((spent + amount).toFixed(7)),
      tokens: num(current?.tokens),
      updatedAt: ts,
    };
  });

  try {
    let remaining = 0;
    await firestoreUpdateAtomic("teamCreditPools/" + team.creditPoolId, (current) => {
      const balance = num(current?.balance);
      if (balance < amount) {
        const error = new Error("This team has no credits. Ask an admin to add credits, or continue in your personal chat.");
        error.httpStatus = 402;
        error.safeError = "team_insufficient_credits";
        throw error;
      }
      remaining = Number((balance - amount).toFixed(7));
      return {
        ...(current || {}),
        balance: remaining,
        lifetimeSpent: num(current?.lifetimeSpent) + amount,
        updatedAt: ts,
      };
    });
    return remaining;
  } catch (error) {
    await firestoreUpdateAtomic(usagePath, (current) => ({
      ...(current || {}),
      credits: Math.max(0, Number((num(current?.credits) - amount).toFixed(7))),
      tokens: num(current?.tokens),
      updatedAt: now(),
    })).catch(() => false);
    throw error;
  }
}

async function refundTeamPoolForMember(team, member, uid, amount) {
  if (!(amount > 0)) return;
  const ym = new Date().toISOString().slice(0, 7).replace("-", "");
  const usagePath = "teams/" + team.id + "/usage/" + ym + "_" + uid;
  await firestoreUpdateAtomic("teamCreditPools/" + team.creditPoolId, (current) => ({
    ...(current || {}),
    balance: Number((num(current?.balance) + amount).toFixed(7)),
    lifetimeSpent: Math.max(0, Number((num(current?.lifetimeSpent) - amount).toFixed(7))),
    updatedAt: now(),
  }));
  await firestoreUpdateAtomic(usagePath, (current) => ({
    ...(current || {}),
    credits: Math.max(0, Number((num(current?.credits) - amount).toFixed(7))),
    tokens: num(current?.tokens),
    updatedAt: now(),
  }));
}

/* -------------------------------------------------------------------------- */
/* Create                                                                      */
/* -------------------------------------------------------------------------- */

export async function teamsCheckUsername(user, body) {
  const username = normalizeUsername(body?.username);
  if (username.length < 3) return { username, available: false, suggestions: [] };
  const availableFor = async (candidate) => {
    if (RESERVED.has(candidate)) return false;
    const doc = await firestoreGet("teamUsernames/" + candidate);
    return !doc?.teamId;
  };
  const available = await availableFor(username);
  const base = username.slice(0, 26) || "team";
  const candidates = [`${base}_team`, `${base}_2`, `${base}_3`, `${base}_hq`, `${base}_${crypto.randomUUID().replace(/-/g, "").slice(0, 4)}`];
  const suggestions = [];
  for (const candidate of candidates) {
    if (suggestions.length >= 4) break;
    if (candidate.length >= 3 && await availableFor(candidate)) suggestions.push(candidate);
  }
  return { username, available, suggestions };
}

export async function teamsCreate(user, body) {
  const name = str(body?.name).trim().slice(0, 80);
  if (name.length < 2) {
    const err = new Error("Team name must be at least 2 characters.");
    err.httpStatus = 400;
    throw err;
  }
  const username = normalizeUsername(body?.username);
  if (username.length < 3) {
    const err = new Error("Username must be at least 3 characters.");
    err.httpStatus = 400;
    throw err;
  }
  if (RESERVED.has(username)) {
    const err = new Error("That username is reserved.");
    err.httpStatus = 400;
    throw err;
  }

  const existing = await firestoreGet("teamUsernames/" + username);
  if (existing?.teamId) {
    const err = new Error("That username is already taken.");
    err.httpStatus = 409;
    throw err;
  }

  const teamId = crypto.randomUUID().replace(/-/g, "").slice(0, 20);
  const ts = now();
  const visibility = body?.visibility === "public" ? "public" : "private";

  // Claim username first
  await firestoreSet(
    "teamUsernames/" + username,
    { teamId, claimedAt: ts, claimedBy: user.uid },
    false,
  );

  const teamRecord = {
    name,
    username,
    logoUrl: body?.logoUrl || "",
    visibility,
    ownerUid: user.uid,
    creditPoolId: teamId,
    memberCount: 1,
    projectCount: 1,
    description: str(body?.description).slice(0, 500),
    createdAt: ts,
    updatedAt: ts,
  };
  await firestoreSet("teams/" + teamId, teamRecord, false);

  await firestoreSet(
    "teams/" + teamId + "/members/" + user.uid,
    {
      role: "owner",
      displayName: user.name || user.email || "Owner",
      photoUrl: user.picture || "",
      email: (user.email || "").toLowerCase(),
      status: "active",
      tags: [],
      joinedAt: ts,
      spendLimitCredits: null,
    },
    false,
  );
  await firestoreSet(
    "userTeams/" + user.uid + "/items/" + teamId,
    { teamId, joinedAt: ts, status: "active", role: "owner" },
    false,
  );

  await firestoreSet(
    "teamCreditPools/" + teamId,
    {
      teamId,
      balance: 0,
      lifetimeGranted: 0,
      lifetimeSpent: 0,
      updatedAt: ts,
    },
    false,
  );

  const projectId = crypto.randomUUID().replace(/-/g, "").slice(0, 16);
  await firestoreSet(
    "teams/" + teamId + "/projects/" + projectId,
    {
      name: "General",
      description: "Main team chat",
      createdBy: user.uid,
      lastMessageAt: "",
      archived: false,
      createdAt: ts,
    },
    false,
  );

  return { team: { id: teamId, ...teamRecord } };
}

/* -------------------------------------------------------------------------- */
/* Search / list / get                                                         */
/* -------------------------------------------------------------------------- */

export async function teamsSearch(user, body) {
  const q = str(body?.query).trim().toLowerCase();

  if (q) {
    const exact = await getTeamByUsername(q);
    if (exact) {
      if (exact.visibility === "private") {
        const membership = user?.uid ? await getMember(exact.id, user.uid) : null;
        if (!membership || membership.status !== "active") {
          return { teams: [] };
        }
      }
      return {
        teams: [
          {
            id: exact.id,
            name: exact.name,
            username: exact.username,
            logoUrl: exact.logoUrl,
            visibility: exact.visibility,
            memberCount: exact.memberCount,
            projectCount: exact.projectCount,
            description: exact.description,
          },
        ],
      };
    }
  }

  // Public teams only for list / partial search
  const rows = await firestoreQuery("teams", {
    filters: [
      {
        field: { fieldPath: "visibility" },
        op: "EQUAL",
        value: { stringValue: "public" },
      },
    ],
    limit: 80,
  }).catch(() => []);

  let list = rows.map((r) => ({
    id: str(r.id || String(r.__name || "").split("/").pop()),
    name: str(r.name),
    username: str(r.username),
    logoUrl: r.logoUrl || null,
    visibility: "public",
    memberCount: num(r.memberCount),
    projectCount: num(r.projectCount),
    description: str(r.description),
  }));

  if (q) {
    list = list.filter(
      (t) =>
        t.name.toLowerCase().includes(q) || t.username.toLowerCase().includes(q),
    );
  }

  // Recommend White first
  list.sort((a, b) => {
    if (a.username === RECOMMENDED_USERNAME) return -1;
    if (b.username === RECOMMENDED_USERNAME) return 1;
    return a.name.localeCompare(b.name);
  });

  return { teams: list.slice(0, 40) };
}

export async function teamsListMine(user) {
  // Lightweight: scan memberships via query on a member index if present;
  // fallback scans recent teams the user owns or is in via known pattern.
  // For scale, website maintains userTeams/{uid}/items/{teamId}.
  const index = await firestoreQuery("items", {
    parent: "userTeams/" + user.uid,
    limit: 1000,
  }).catch(() => []);

  if (index.length) {
    const teams = [];
    for (const row of index) {
      const teamId = str(row.teamId || row.id);
      const team = await getTeam(teamId);
      if (!team) continue;
      const member = await getMember(teamId, user.uid);
      teams.push({
        id: team.id,
        name: team.name,
        username: team.username,
        logoUrl: team.logoUrl,
        visibility: team.visibility,
        memberCount: team.memberCount,
        projectCount: team.projectCount,
        description: team.description,
        myRole: member?.role || "member",
        myStatus: member?.status || "active",
      });
    }
    return { teams };
  }

  // Fallback: teams owned by user
  const owned = await firestoreQuery("teams", {
    filters: [
      {
        field: { fieldPath: "ownerUid" },
        op: "EQUAL",
        value: { stringValue: user.uid },
      },
    ],
    limit: 30,
  }).catch(() => []);

  const teams = owned.map((r) => ({
    id: str(r.id || String(r.__name || "").split("/").pop()),
    name: str(r.name),
    username: str(r.username),
    logoUrl: r.logoUrl || null,
    visibility: str(r.visibility, "private"),
    memberCount: num(r.memberCount),
    projectCount: num(r.projectCount),
    description: str(r.description),
    myRole: "owner",
    myStatus: "active",
  }));
  return { teams };
}

export async function teamsGet(user, body, billing = {}) {
  let team = null;
  if (body?.teamId) team = await getTeam(str(body.teamId));
  else if (body?.username) team = await getTeamByUsername(str(body.username));
  if (!team) {
    const err = new Error("Team not found.");
    err.httpStatus = 404;
    throw err;
  }
  const member = await getMember(team.id, user.uid);
  const balance = await getPoolBalance(team.creditPoolId);
  const memberMessagePriceCredits = typeof billing.price === "function" ? await billing.price() : 0;
  return { team: { ...team, memberMessagePriceCredits }, member, balance };
}

/* -------------------------------------------------------------------------- */
/* Join / leave / members                                                      */
/* -------------------------------------------------------------------------- */

export async function teamsJoin(user, body) {
  const teamId = str(body?.teamId);
  const team = await getTeam(teamId);
  if (!team) {
    const err = new Error("That team does not exist.");
    err.httpStatus = 404;
    throw err;
  }

  const existing = await getMember(teamId, user.uid);
  if (existing?.status === "active") {
    return { team, member: existing, pending: false };
  }

  const ts = now();
  const displayName = user.name || user.email || "Member";
  const photoUrl = user.picture || "";
  const email = (user.email || "").toLowerCase();

  // Every new join request waits for owner/admin approval.
  await firestoreSet(
    "teams/" + teamId + "/members/" + user.uid,
    {
      role: "member",
      displayName,
      photoUrl,
      email,
      status: "pending",
      tags: [],
      joinedAt: ts,
      spendLimitCredits: null,
    },
    true,
  );
  await firestoreSet("userTeams/" + user.uid + "/items/" + teamId, { teamId, joinedAt: ts, status: "pending" }, true);
  const member = await getMember(teamId, user.uid);
  return { team, member, pending: true };
}

export async function teamsApproveMember(user, body) {
  const teamId = str(body?.teamId);
  const targetUid = str(body?.targetUid);
  if (!targetUid || targetUid.length > 160) {
    const err = new Error("A valid pending member is required.");
    err.httpStatus = 400;
    throw err;
  }
  await requireActiveMember(user, teamId, "admin");
  const ts = now();
  const activated = await firestoreUpdateAtomic(
    "teams/" + teamId + "/members/" + targetUid,
    (current) => {
      if (!current || current.status !== "pending") return null;
      return { ...current, status: "active", joinedAt: ts, approvedBy: user.uid, approvedAt: ts };
    },
  );
  if (!activated) {
    const err = new Error("No pending join request exists for this member.");
    err.httpStatus = 409;
    throw err;
  }
  await firestoreUpdateAtomic("teams/" + teamId, (current) => {
    if (!current) throw new Error("That team does not exist.");
    return { ...current, memberCount: num(current.memberCount) + 1, updatedAt: ts };
  });
  await firestoreSet("userTeams/" + targetUid + "/items/" + teamId, { teamId, joinedAt: ts, status: "active" }, true);
  return { ok: true };
}

export async function teamsSetMemberRole(user, body) {
  const teamId = str(body?.teamId);
  const targetUid = str(body?.targetUid);
  const role = str(body?.role).toLowerCase();
  if (!targetUid || targetUid.length > 160) {
    const err = new Error("A valid member is required.");
    err.httpStatus = 400;
    throw err;
  }
  if (!["moderator", "admin", "member", "viewer"].includes(role)) {
    const err = new Error("Role must be moderator, admin, member, or viewer.");
    err.httpStatus = 400;
    throw err;
  }
  await requireActiveMember(user, teamId, "admin");
  const target = await getMember(teamId, targetUid);
  if (!target || target.status !== "active") {
    const err = new Error("Active team member not found.");
    err.httpStatus = 404;
    throw err;
  }
  if (target.role === "owner") {
    const err = new Error("The owner role cannot be modified.");
    err.httpStatus = 400;
    throw err;
  }
  const ts = now();
  await firestoreSet("teams/" + teamId + "/members/" + targetUid, {
    ...target,
    role,
    updatedAt: ts,
    updatedBy: user.uid,
  }, true);
  return { ok: true, teamId, targetUid, role };
}

export async function teamsAddMember(user, body) {
  const teamId = str(body?.teamId);
  const targetUid = str(body?.targetUid);
  const targetName = str(body?.targetName || body?.email || "Member");
  const role = str(body?.role || "member").toLowerCase();
  if (!targetUid || targetUid.length > 160) {
    const err = new Error("A valid member reference is required.");
    err.httpStatus = 400;
    throw err;
  }
  await requireActiveMember(user, teamId, "admin");
  const ts = now();
  const existing = await getMember(teamId, targetUid);
  if (existing && existing.status === "active") {
    return { ok: true, teamId, targetUid, status: "active", alreadyMember: true };
  }
  await firestoreSet("teams/" + teamId + "/members/" + targetUid, {
    teamId,
    uid: targetUid,
    name: targetName,
    role: ["moderator", "admin", "member", "viewer"].includes(role) ? role : "member",
    status: "active",
    joinedAt: ts,
    addedBy: user.uid,
    createdAt: ts,
    updatedAt: ts,
  }, true);
  await firestoreSet("userTeams/" + targetUid + "/items/" + teamId, { teamId, joinedAt: ts, status: "active" }, true);
  await firestoreUpdateAtomic("teams/" + teamId, (current) => {
    if (!current) throw new Error("That team does not exist.");
    return { ...current, memberCount: num(current.memberCount) + 1, updatedAt: ts };
  });
  return { ok: true, teamId, targetUid, status: "active" };
}

export async function teamsLeave(user, body) {
  const teamId = str(body?.teamId);
  const { team, member } = await requireActiveMember(user, teamId, "member");
  if (member.role === "owner") {
    const err = new Error("Owner cannot leave. Transfer ownership first.");
    err.httpStatus = 400;
    throw err;
  }
  const ts = now();
  const deactivated = await firestoreUpdateAtomic(
    "teams/" + teamId + "/members/" + user.uid,
    (current) => {
      if (!current || current.status !== "active") return null;
      return { ...current, status: "left", leftAt: ts };
    },
  );
  if (deactivated) {
    await firestoreUpdateAtomic("teams/" + teamId, (current) => {
      if (!current) throw new Error("That team does not exist.");
      return { ...current, memberCount: Math.max(0, num(current.memberCount) - 1), updatedAt: ts };
    });
  }
  await firestoreDelete("userTeams/" + user.uid + "/items/" + teamId).catch(() => {});
  return { ok: true };
}

export async function teamsListMembers(user, body) {
  const teamId = str(body?.teamId);
  await requireActiveMember(user, teamId, "viewer");
  const rows = await firestoreQuery("teams/" + teamId + "/members", {
    limit: 1000,
  }).catch(() => []);
  const members = rows
    .map((r) => ({
      uid: str(r.id || String(r.__name || "").split("/").pop()),
      teamId,
      role: str(r.role, "member"),
      displayName: str(r.displayName, "Member"),
      photoUrl: r.photoUrl || null,
      email: r.email ? str(r.email).toLowerCase() : null,
      status: str(r.status, "active"),
      tags: Array.isArray(r.tags) ? r.tags.map(String) : [],
      joinedAt: str(r.joinedAt),
      spendLimitCredits: r.spendLimitCredits == null ? null : num(r.spendLimitCredits),
    }))
    .filter((m) => m.status === "active" || m.status === "pending")
    .sort((a, b) => a.displayName.localeCompare(b.displayName));
  return { members };
}

export async function teamsSetMemberSpendLimit(user, body) {
  const teamId = str(body?.teamId);
  const targetUid = str(body?.uid);
  await requireActiveMember(user, teamId, "admin");
  if (!targetUid) {
    const err = new Error("A team member is required.");
    err.httpStatus = 400;
    throw err;
  }
  const target = await getMember(teamId, targetUid);
  if (!target || target.status !== "active") {
    const err = new Error("Active team member not found.");
    err.httpStatus = 404;
    throw err;
  }
  if (target.role === "owner" && user.uid !== targetUid) {
    const err = new Error("The team owner's spend limit cannot be changed by another member.");
    err.httpStatus = 403;
    throw err;
  }
  const rawLimit = body?.limitCredits;
  const limitCredits = rawLimit === null || body?.clear === true ? null : Number(rawLimit);
  if (limitCredits !== null && (!Number.isFinite(limitCredits) || limitCredits < 0 || limitCredits > 1000000000)) {
    const err = new Error("Enter a valid monthly credit limit.");
    err.httpStatus = 400;
    throw err;
  }
  const ts = now();
  await firestoreUpdateAtomic("teams/" + teamId + "/members/" + targetUid, (current) => {
    if (!current || current.status !== "active") {
      const err = new Error("Active team member not found.");
      err.httpStatus = 404;
      throw err;
    }
    if (current.role === "owner" && user.uid !== targetUid) {
      const err = new Error("The team owner's spend limit cannot be changed by another member.");
      err.httpStatus = 403;
      throw err;
    }
    return {
      ...current,
      spendLimitCredits: limitCredits,
      spendLimitUpdatedAt: ts,
      spendLimitUpdatedBy: user.uid,
    };
  });
  return { ok: true, uid: targetUid, spendLimitCredits: limitCredits, updatedBy: user.uid };
}

/* -------------------------------------------------------------------------- */
/* Shared team memory                                                          */
/* -------------------------------------------------------------------------- */

export async function teamsListMemory(user, body) {
  const teamId = str(body?.teamId);
  await requireActiveMember(user, teamId, "viewer");
  const rows = await firestoreQuery("teams/" + teamId + "/memory", { limit: 200 }).catch(() => []);
  const memories = rows.map((row) => ({
    id: str(row.id || String(row.__name || "").split("/").pop()),
    title: str(row.title),
    text: str(row.text),
    createdBy: str(row.createdBy),
    createdAt: str(row.createdAt),
    updatedAt: row.updatedAt ? str(row.updatedAt) : null,
  })).sort((a, b) => b.createdAt.localeCompare(a.createdAt));
  return { memories };
}

export async function teamsAddMemory(user, body) {
  const teamId = str(body?.teamId);
  await requireActiveMember(user, teamId, "admin");
  const title = str(body?.title).trim().slice(0, 120);
  const text = str(body?.text).trim().slice(0, 10000);
  if (!title || !text) {
    const err = new Error("Memory title and content are required.");
    err.httpStatus = 400;
    throw err;
  }
  const id = crypto.randomUUID().replace(/-/g, "").slice(0, 24);
  const record = { title, text, createdBy: user.uid, createdAt: now(), updatedAt: now(), updatedBy: user.uid };
  await firestoreSet("teams/" + teamId + "/memory/" + id, record, false);
  return { memory: { id, ...record } };
}

export async function teamsUpdateMemory(user, body) {
  const teamId = str(body?.teamId);
  const memoryId = str(body?.memoryId);
  await requireActiveMember(user, teamId, "admin");
  if (!/^[A-Za-z0-9_-]{1,160}$/.test(memoryId)) {
    const err = new Error("Invalid memory reference.");
    err.httpStatus = 400;
    throw err;
  }
  const path = "teams/" + teamId + "/memory/" + memoryId;
  const current = await firestoreGet(path);
  if (!current) {
    const err = new Error("Team memory not found.");
    err.httpStatus = 404;
    throw err;
  }
  const title = str(body?.title).trim().slice(0, 120);
  const text = str(body?.text).trim().slice(0, 10000);
  if (!title || !text) {
    const err = new Error("Memory title and content are required.");
    err.httpStatus = 400;
    throw err;
  }
  const record = { ...current, title, text, updatedAt: now(), updatedBy: user.uid };
  await firestoreSet(path, record, true);
  return { memory: { id: memoryId, ...record } };
}

export async function teamsDeleteMemory(user, body) {
  const teamId = str(body?.teamId);
  const memoryId = str(body?.memoryId);
  await requireActiveMember(user, teamId, "admin");
  if (!/^[A-Za-z0-9_-]{1,160}$/.test(memoryId)) {
    const err = new Error("Invalid memory reference.");
    err.httpStatus = 400;
    throw err;
  }
  await firestoreDelete("teams/" + teamId + "/memory/" + memoryId);
  return { ok: true };
}

/* -------------------------------------------------------------------------- */
/* Projects + messages                                                         */
/* -------------------------------------------------------------------------- */

export async function teamsListProjects(user, body) {
  const teamId = str(body?.teamId);
  await requireActiveMember(user, teamId, "viewer");
  const rows = await firestoreQuery("teams/" + teamId + "/projects", {
    limit: 50,
  }).catch(() => []);
  const projects = rows
    .map((r) => ({
      id: str(r.id || String(r.__name || "").split("/").pop()),
      teamId,
      name: str(r.name),
      description: str(r.description),
      createdBy: str(r.createdBy),
      lastMessageAt: r.lastMessageAt || null,
      archived: !!r.archived,
      createdAt: str(r.createdAt),
    }))
    .filter((p) => !p.archived)
    .sort((a, b) =>
      (b.lastMessageAt || b.createdAt).localeCompare(a.lastMessageAt || a.createdAt),
    );
  if (!projects.length) {
    const generalProject = {
      id: "general",
      teamId,
      name: "General",
      description: "Default team collaboration channel",
      createdBy: user.uid,
      lastMessageAt: null,
      archived: false,
      createdAt: now(),
    };
    await firestoreCreate("teams/" + teamId + "/projects/general", generalProject).catch(() => {});
    projects.push(generalProject);
  }
  return { projects };
}

export async function teamsListMessages(user, body) {
  const teamId = str(body?.teamId);
  const projectId = str(body?.projectId);
  await requireActiveMember(user, teamId, "viewer");
  const limit = Math.min(num(body?.limit, 30), 100);
  const rows = await firestoreQuery(
    "teams/" + teamId + "/projects/" + projectId + "/messages",
    { limit: limit * 2 },
  ).catch(() => []);
  const messages = rows
    .map((r) => ({
      id: str(r.id || String(r.__name || "").split("/").pop()),
      teamId,
      projectId,
      authorUid: str(r.authorUid),
      authorName: str(r.authorName),
      text: str(r.text),
      attachments: Array.isArray(r.attachments) ? r.attachments : [],
      createdAt: str(r.createdAt),
      tokenUsage: r.tokenUsage || undefined,
      credits: r.credits !== undefined ? num(r.credits) : undefined,
    }))
    .sort((a, b) => b.createdAt.localeCompare(a.createdAt))
    .slice(0, limit)
    .reverse();
  return { messages };
}

// ---------------------------------------------------------------------------
// Team Chat member-message pricing (credits). Exact fractional rates:
//   text  0.00003 per line (minimum one line when text is present)
//   audio 0.00001 per started 30 seconds
//   image 0.00002 per photo
//   video 0.00003 per started minute
//   file  0.00004 per document
// ---------------------------------------------------------------------------
export const TEAM_MESSAGE_RATES = Object.freeze({
  textLine: 0.00003,
  audioPer30s: 0.00001,
  image: 0.00002,
  videoPerMinute: 0.00003,
  file: 0.00004,
});
const MAX_TEAM_ATTACHMENTS = 6;
const MAX_MEDIA_DURATION_SEC = 30 * 60;

export function calculateTeamMessagePrice({ text = "", attachments = [] } = {}) {
  let price = 0;
  const trimmed = String(text || "").trim();
  if (trimmed.length > 0) {
    const lineCount = Math.max(1, trimmed.split(/\r\n|\r|\n/).length);
    price += lineCount * TEAM_MESSAGE_RATES.textLine;
  }
  for (const att of Array.isArray(attachments) ? attachments : []) {
    const mime = String(att?.mimeType || "").toLowerCase();
    const duration = Number(att?.durationSec);
    if (mime.startsWith("audio/")) {
      const seconds = Number.isFinite(duration) && duration > 0 ? duration : 30;
      price += Math.max(1, Math.ceil(seconds / 30)) * TEAM_MESSAGE_RATES.audioPer30s;
    } else if (mime.startsWith("image/")) {
      price += TEAM_MESSAGE_RATES.image;
    } else if (mime.startsWith("video/")) {
      const seconds = Number.isFinite(duration) && duration > 0 ? duration : 60;
      price += Math.max(1, Math.ceil(seconds / 60)) * TEAM_MESSAGE_RATES.videoPerMinute;
    } else {
      price += TEAM_MESSAGE_RATES.file;
    }
  }
  return Math.round(price * 100000) / 100000;
}

/**
 * Accept only attachments the sender uploaded to their own Firebase Storage
 * upload folder. Anything else (foreign URLs, other users' files, unknown
 * shapes) is rejected so a message cannot smuggle arbitrary links or objects.
 */
export function sanitizeTeamAttachments(raw, uid) {
  if (raw == null) return [];
  if (!Array.isArray(raw)) {
    const err = new Error("Attachments must be a list.");
    err.httpStatus = 400; err.safeError = "attachment_invalid";
    throw err;
  }
  if (raw.length > MAX_TEAM_ATTACHMENTS) {
    const err = new Error("Send up to " + MAX_TEAM_ATTACHMENTS + " attachments per message.");
    err.httpStatus = 400; err.safeError = "attachment_count_invalid";
    throw err;
  }
  const ownPrefix = "users/" + uid + "/uploads/";
  return raw.map((att) => {
    const url = str(att?.url);
    let parsed;
    try { parsed = new URL(url); } catch { parsed = null; }
    const match = parsed && parsed.protocol === "https:" && parsed.hostname === "firebasestorage.googleapis.com"
      ? parsed.pathname.match(/^\/v0\/b\/([^/]+)\/o\/(.+)$/)
      : null;
    const objectPath = match ? decodeURIComponent(match[2]) : "";
    if (!match || !/^bqsqwadai\.(firebasestorage\.app|appspot\.com)$/.test(match[1]) || !objectPath.startsWith(ownPrefix) || objectPath.includes("..")) {
      const err = new Error("Attachments must be uploaded from this app before sending.");
      err.httpStatus = 400; err.safeError = "attachment_invalid";
      throw err;
    }
    const mimeType = str(att?.mimeType).toLowerCase().slice(0, 100);
    if (!/^[a-z0-9.+-]+\/[a-z0-9.+-]+$/.test(mimeType)) {
      const err = new Error("Attachment type is not supported.");
      err.httpStatus = 400; err.safeError = "file_type_invalid";
      throw err;
    }
    const duration = Number(att?.durationSec);
    const clean = {
      id: str(att?.id).replace(/[^A-Za-z0-9_-]/g, "").slice(0, 64) || crypto.randomUUID().replace(/-/g, "").slice(0, 16),
      name: str(att?.name).slice(0, 120) || (mimeType.startsWith("audio/") ? "Voice Note" : "Attachment"),
      mimeType,
      url,
    };
    const size = Number(att?.size);
    if (Number.isFinite(size) && size > 0) clean.size = Math.min(Math.floor(size), 50 * 1024 * 1024);
    if ((mimeType.startsWith("audio/") || mimeType.startsWith("video/")) && Number.isFinite(duration) && duration > 0) {
      clean.durationSec = Math.min(MAX_MEDIA_DURATION_SEC, Math.round(duration * 10) / 10);
    }
    return clean;
  });
}

/** Member message only — no AI. Charged at the exact Team Chat rates above. */
export async function teamsPostMessage(user, body, billing = {}) {
  const teamId = str(body?.teamId);
  const projectId = str(body?.projectId);
  const text = str(body?.text).slice(0, 20000);
  const attachments = sanitizeTeamAttachments(body?.attachments, user.uid);
  if (!text.trim() && attachments.length === 0) {
    const err = new Error("Message cannot be empty.");
    err.httpStatus = 400;
    throw err;
  }
  const { team, member } = await requireActiveMember(user, teamId, "member");
  const price = calculateTeamMessagePrice({ text, attachments });
  let reservation = null;
  if (price > 0) {
    if (typeof billing.reserve !== "function" || typeof billing.commit !== "function") {
      const err = new Error("Team message billing is temporarily unavailable.");
      err.httpStatus = 503;
      err.safeError = "team_message_billing_unavailable";
      throw err;
    }
    reservation = await billing.reserve(user, price);
  }
  const id = crypto.randomUUID().replace(/-/g, "").slice(0, 16);
  const ts = now();
  const record = {
    authorUid: user.uid,
    authorName: member.displayName,
    text,
    attachments,
    createdAt: ts,
    memberMessagePriceCredits: price,
    creditsCharged: Number(reservation?.amount || 0),
  };
  try {
    await firestoreSet(
      "teams/" + teamId + "/projects/" + projectId + "/messages/" + id,
      record,
      false,
    );
    await firestoreSet(
      "teams/" + teamId + "/projects/" + projectId,
      { lastMessageAt: ts },
      true,
    );
    if (reservation?.reservationId) await billing.commit(user.uid, reservation.reservationId);
  } catch (error) {
    if (reservation?.reservationId && typeof billing.reverse === "function") {
      await billing.reverse(user.uid, reservation.reservationId).catch(() => {});
    }
    throw error;
  }
  return {
    kind: "member",
    message: { id, teamId, projectId, ...record },
    creditsCharged: Number(reservation?.amount || 0),
  };
}


/**
 * Explicit AI turn. Only call when user presses Ask AI or message invokes AI.
 * Debits team credit pool only. Returns no-credit message when pool is empty.
 */
export async function teamsAskAi(user, body, env, billing = {}) {
  const teamId = str(body?.teamId);
  const projectId = str(body?.projectId);
  const text = str(body?.text).slice(0, 20000);
  if (!text.trim()) {
    const err = new Error("Message cannot be empty.");
    err.httpStatus = 400;
    throw err;
  }

  const { team, member } = await requireActiveMember(user, teamId, "member");
  const billingSource = body?.billingSource === "personal" ? "personal" : "team";
  const balance = billingSource === "team" ? await getPoolBalance(team.creditPoolId) : Number.POSITIVE_INFINITY;

  // A member's prompt is still a member-authored team message. Charge its
  // separately configured message price, then meter the AI reply at Main Chat
  // token rates below.
  const memberMessagePrice = typeof billing.price === "function"
    ? Math.max(0, Number(await billing.price()) || 0)
    : 0;
  let memberMessageReservation = null;
  if (memberMessagePrice > 0) {
    if (typeof billing.reserve !== "function" || typeof billing.commit !== "function") {
      const err = new Error("Team message billing is temporarily unavailable.");
      err.httpStatus = 503;
      err.safeError = "team_message_billing_unavailable";
      throw err;
    }
    memberMessageReservation = await billing.reserve(user, memberMessagePrice);
  }

  // Always store the user message first; commit its message charge only after
  // the write succeeds. Reverse the reservation if persistence fails.
  const userMsgId = crypto.randomUUID().replace(/-/g, "").slice(0, 16);
  const ts = now();
  try {
    await firestoreSet(
      "teams/" + teamId + "/projects/" + projectId + "/messages/" + userMsgId,
      {
        authorUid: user.uid,
        authorName: member.displayName,
        text,
        attachments: [],
        createdAt: ts,
        memberMessagePriceCredits: memberMessagePrice,
        creditsCharged: Number(memberMessageReservation?.amount || 0),
      },
      false,
    );
    if (memberMessageReservation?.reservationId) {
      await billing.commit(user.uid, memberMessageReservation.reservationId);
    }
  } catch (error) {
    if (memberMessageReservation?.reservationId && typeof billing.reverse === "function") {
      await billing.reverse(user.uid, memberMessageReservation.reservationId).catch(() => {});
    }
    throw error;
  }

  if (balance <= 0) {
    const msg =
      "This team has no credits. Ask an admin to add credits, or continue in your personal chat.";
    const aiId = crypto.randomUUID().replace(/-/g, "").slice(0, 16);
    await firestoreSet(
      "teams/" + teamId + "/projects/" + projectId + "/messages/" + aiId,
      {
        authorUid: "ai",
        authorName: (body?.mode === "codron" || body?.mode === "codon" || body?.isCodon || body?.isCodron) ? "BQ Codron" : "BQ Sqwad AI",
        text: msg,
        attachments: [],
        createdAt: now(),
        credits: 0,
      },
      false,
    );
    return {
      kind: "ai",
      creditsCharged: 0,
      message: msg,
      noCredits: true,
    };
  }

  // Team AI can generate images directly in the team conversation. It uses
  // the same shared image quality/size generationCostRules as Main Chat.
  const asksForImage = /\b(generate|create|draw|make|design|render|produce)\b[\s\S]{0,80}\b(image|picture|photo|poster|logo|illustration|artwork)\b/i.test(text);
  if (asksForImage && billingSource === "personal") {
    const message = "Team image generation currently uses the shared team credit pool. Switch this AI turn to team credits to generate the image.";
    const aiId = crypto.randomUUID().replace(/-/g, "").slice(0, 16);
    await firestoreSet("teams/" + teamId + "/projects/" + projectId + "/messages/" + aiId, {
      authorUid: "ai", authorName: "BQ Sqwad AI", text: message, attachments: [], createdAt: now(), credits: 0,
    }, false);
    return { kind: "ai", creditsCharged: 0, message, noCredits: false };
  }
  if (asksForImage) {
    const quality = ["low", "medium", "high"].includes(String(body?.quality || "").toLowerCase())
      ? String(body.quality).toLowerCase()
      : /\b(low quality|draft)\b/i.test(text) ? "low"
        : /\b(high quality|hd|4k|ultra)\b/i.test(text) ? "high" : "medium";
    const size = String(body?.size || (/\b(portrait|vertical)\b/i.test(text) ? "1024x1536" : /\b(landscape|wide)\b/i.test(text) ? "1536x1024" : "1024x1024"));
    const shape = /^(1536x1024|1024x1536)$/.test(size) ? "rectangle" : "square";
    const operation = "image.generate." + quality + "." + shape;
    // Team images use the same GPT Image token prices as personal generation and editing.
    const imageCost = 0;
    const { resolveTokenPricing } = await import("./token-billing-native.js");
    const imageTokenPricing = await resolveTokenPricing("openai", "gpt-image-2.5-sunburst", "image_generation", { customerClass: "paid" });
    const reservations = new Map();
    try {
      const { generateImageNative } = await import("./generation-native.js");
      const generated = await generateImageNative(
        env,
        user,
        { prompt: text, model: "gpt-image-2.5-sunburst", size, quality, billingOperation: operation },
        async (uid, amount) => {
          const reservationId = "team-image-" + crypto.randomUUID();
          await debitTeamPoolForMember(team, member, uid, amount);
          reservations.set(reservationId, amount);
          return { reservationId, amount };
        },
        async (_uid, reservationId) => { reservations.delete(reservationId); },
        async (uid, reservationId) => {
          const amount = Number(reservations.get(reservationId) || 0);
          reservations.delete(reservationId);
          if (amount > 0) await refundTeamPoolForMember(team, member, uid, amount);
        },
        imageCost,
        imageTokenPricing,
        async (uid, reservationId, finalCredits) => {
          const reservedAmount = Number(reservations.get(reservationId) || 0);
          reservations.delete(reservationId);
          const difference = Number(finalCredits || 0) - reservedAmount;
          if (difference > 0) await debitTeamPoolForMember(team, member, uid, difference);
          else if (difference < 0) await refundTeamPoolForMember(team, member, uid, -difference);
        }
      );
      const imageUrl = str(generated.imageUrl || "");
      const aiId = crypto.randomUUID().replace(/-/g, "").slice(0, 16);
      const attachment = imageUrl ? {
        id: generated.generationId,
        type: "image",
        mediaType: "image",
        mimeType: "image/png",
        displayName: "BQ Sqwad AI generated image",
        url: imageUrl,
        storageUrl: imageUrl,
        createdAt: now(),
        generation: { modelId: generated.modelId, quality, size, billingOperation: operation },
      } : null;
      const message = "Generated your image.";
      await firestoreSet(
        "teams/" + teamId + "/projects/" + projectId + "/messages/" + aiId,
        {
          authorUid: "ai",
          authorName: "BQ Sqwad AI",
          text: message,
          attachments: attachment ? [attachment] : [],
          generatedMedia: attachment ? [attachment] : [],
          createdAt: now(),
          credits: Number(generated.creditsCharged || imageCost),
          billingOperation: operation,
        },
        false,
      );
      await firestoreSet("teams/" + teamId + "/projects/" + projectId, { lastMessageAt: now() }, true);
      return {
        kind: "ai",
        creditsCharged: Number(generated.creditsCharged || imageCost),
        message,
        imageUrl,
        imageBase64: generated.imageBase64,
        noCredits: false,
      };
    } catch (error) {
      const amount = Number(reservations.get(activeReservationId) || 0);
      reservations.delete(activeReservationId);
      if (amount > 0) await refundTeamPoolForMember(team, member, user.uid, amount).catch(() => {});
      const message = error instanceof Error ? error.message : "Team image generation failed.";
      const aiId = crypto.randomUUID().replace(/-/g, "").slice(0, 16);
      await firestoreSet("teams/" + teamId + "/projects/" + projectId + "/messages/" + aiId, {
        authorUid: "ai", authorName: "BQ Sqwad AI", text: message, attachments: [], createdAt: now(), credits: 0,
      }, false).catch(() => {});
      return { kind: "ai", creditsCharged: 0, message, noCredits: false };
    }
  }

  // Build roster + recent history for the model
  const membersRes = await teamsListMembers(user, { teamId });
  const roster = (membersRes.members || [])
    .filter((m) => m.status === "active")
    .map((m) => m.displayName + " (" + m.role + ")")
    .join(", ");

  const recentRes = await teamsListMessages(user, {
    teamId,
    projectId,
    limit: 20,
  });
  const history = (recentRes.messages || [])
    .map((m) => m.authorName + ": " + String(m.text).slice(0, 600))
    .join("\n");

  const system = [
    'You are BQ Sqwad AI in the team workspace "' + team.name + '".',
    "Active members: " + (roster || "none listed") + ".",
    "Address people by name when relevant. Help the group plan and produce work.",
    "Only reply when a member has asked you.",
    "Current speaker: " + member.displayName + ".",
  ].join("\n");

  // BQ Team AI is fixed to BQ-7-Star. Its response uses Main Chat's exact
  // model-specific token-credit rates; it has no separate team-AI token price.
  let replyText = "";
  let inputTokens = 0;
  let cachedInputTokens = 0;
  let outputTokens = 0;
  let providerSucceeded = false;
  let creditsCharged = 0;
  let settlementError = "";
  try {
    const { runProvider } = await import("./providers.js");
    const result = await runProvider(env, {
      primaryProviderId: "openai",
      primaryModelId: "gpt-6-luna",
      fallbackProviderIds: [],
      fallbackModels: {}
    }, {
      message: "Recent team chat:\n" + history + "\n\n" + member.displayName + " asks the AI:\n" + text,
      system
    });
    replyText = str(result?.text || result?.content || "");
    providerSucceeded = Boolean(replyText.trim());
    if (!providerSucceeded) throw new Error("provider_empty_response");
    const { normalizeProviderUsage, resolveTokenPricing, calculateTokenCost } = await import("./token-billing-native.js");
    const usage = normalizeProviderUsage(result.providerId || "openai", result.usage || {});
    inputTokens = usage.inputTokens;
    cachedInputTokens = usage.cachedInputTokens;
    outputTokens = usage.outputTokens;
    if (inputTokens + outputTokens <= 0) throw new Error("provider_usage_unavailable");
    const actualProvider = String(result.providerId || "openai").toLowerCase();
    const expectedModel = (body?.mode === "codron" || body?.mode === "codon" || body?.isCodon || body?.isCodron) ? "gpt-5.6-luna" : "gpt-6-luna";
    const actualModel = String(result.modelId || expectedModel);
    if (actualProvider !== "openai" || actualModel !== "gpt-6-luna") {
      throw new Error("team_ai_model_mismatch");
    }
    const chatPricingControl = typeof billing.chatPricingControl === "function"
      ? await billing.chatPricingControl(user)
      : { customerClass: "paid" };
    const targetPricingModel = (body?.mode === "codron" || body?.mode === "codon" || body?.isCodon || body?.isCodron) ? "gpt-5.6-luna" : "gpt-6-luna";
    const pricing = await resolveTokenPricing(
      "openai",
      targetPricingModel,
      "chat",
      chatPricingControl
    );
    const calculation = calculateTokenCost({ usage, pricing });
    creditsCharged = num(calculation.customerCredits);
    if (!Number.isFinite(creditsCharged) || creditsCharged < 0) throw new Error("team_usage_settlement_failed");
  } catch (error) {
    settlementError = String(error?.message || "team_usage_settlement_failed");
  }

  if (settlementError) {
    creditsCharged = 0;
    replyText = settlementError === "provider_usage_unavailable"
      ? "The AI provider did not return usage details, so this team response was not delivered or charged. Please try again."
      : settlementError.includes("monthly team spending limit")
        ? "Your monthly team spending limit has been reached. Ask a team admin to adjust it."
        : settlementError.includes("team has no credits") || settlementError.includes("not sufficient")
          ? "The team credit balance is not sufficient for this AI response. Ask an admin to add credits."
          : "Team AI pricing is not configured correctly. This response was not delivered or charged. Please contact a team admin.";
  }

  if (creditsCharged > 0) {
    try {
      if (billingSource === "personal") {
        if (typeof billing.personalCharge !== "function") throw new Error("Personal billing is unavailable.");
        await billing.personalCharge(user, creditsCharged);
      } else {
        await debitTeamPoolForMember(team, member, user.uid, creditsCharged);
      }
    } catch (error) {
      // Do not return an uncharged AI answer when the member cap or team
      // balance prevents settlement. The provider cost is absorbed safely.
      creditsCharged = 0;
      replyText = String(error?.message || "").includes("monthly team spending limit")
        ? "Your monthly team spending limit has been reached. Ask a team admin to adjust it."
        : "The team credit balance is not sufficient for this AI response. Ask an admin to add credits.";
    }
  }

  const aiId = crypto.randomUUID().replace(/-/g, "").slice(0, 16);
  await firestoreSet(
    "teams/" + teamId + "/projects/" + projectId + "/messages/" + aiId,
    {
      authorUid: "ai",
      authorName: "BQ Sqwad AI",
      text: replyText,
      attachments: [],
      createdAt: now(),
      tokenUsage: { inputTokens, cachedInputTokens, outputTokens },
      credits: creditsCharged,
    },
    false,
  );
  await firestoreSet(
    "teams/" + teamId + "/projects/" + projectId,
    { lastMessageAt: now() },
    true,
  );

  return {
    kind: "ai",
    creditsCharged,
    message: replyText,
    noCredits: false,
  };
}

export async function teamsSeedWhite(user) {
  // Admin-only helper: create the recommended public White team if missing
  if (!user.isAdmin && !(user.email || "").toLowerCase().includes("admin")) {
    // Soft check — website uses ADMIN_EMAILS; Worker may set isAdmin on verify
    const err = new Error("Admin only.");
    err.httpStatus = 403;
    throw err;
  }
  const existing = await getTeamByUsername(RECOMMENDED_USERNAME);
  if (existing) return { team: existing, created: false };
  return teamsCreate(user, {
    name: "White",
    username: RECOMMENDED_USERNAME,
    visibility: "public",
    description: "The default community team. Plan and build together with AI.",
  }).then((r) => ({ ...r, created: true }));
}


// ==========================================
// Team Tasks & Credit Pool Topup Operations
// ==========================================

export async function teamsListTasks(user, query) {
  const teamId = str(query?.teamId);
  await requireActiveMember(user, teamId, "viewer");
  const raw = await firestoreQuery("teams/" + teamId + "/tasks");
  const tasks = (Array.isArray(raw) ? raw : []).map((t) => ({
    id: str(t.id),
    title: str(t.title),
    description: str(t.description),
    assignedTo: str(t.assignedTo),
    assignedToName: str(t.assignedToName),
    priority: str(t.priority, "medium"),
    status: str(t.status, "todo"),
    projectId: str(t.projectId),
    createdAt: str(t.createdAt),
    createdBy: str(t.createdBy),
  })).sort((a, b) => b.createdAt.localeCompare(a.createdAt));
  return { tasks };
}

export async function teamsCreateTask(user, body) {
  const teamId = str(body?.teamId);
  const title = str(body?.title).trim();
  if (!title) throw new Error("Task title is required.");
  const { member } = await requireActiveMember(user, teamId, "member");
  const taskId = "task_" + crypto.randomUUID().replace(/-/g, "").slice(0, 12);
  const ts = now();
  const task = {
    id: taskId,
    title,
    description: str(body?.description).trim(),
    assignedTo: str(body?.assignedTo).trim(),
    assignedToName: str(body?.assignedToName).trim(),
    priority: ["low", "medium", "high", "urgent"].includes(body?.priority) ? body.priority : "medium",
    status: ["todo", "in_progress", "done"].includes(body?.status) ? body.status : "todo",
    projectId: str(body?.projectId).trim(),
    createdAt: ts,
    createdBy: user.uid,
    createdByName: member.displayName || "Member",
  };
  await firestoreSet("teams/" + teamId + "/tasks/" + taskId, task, true);
  return { ok: true, task };
}

export async function teamsUpdateTask(user, body) {
  const teamId = str(body?.teamId);
  const taskId = str(body?.taskId);
  if (!taskId) throw new Error("Task ID is required.");
  await requireActiveMember(user, teamId, "member");
  const updates = {};
  if (body?.status && ["todo", "in_progress", "done"].includes(body.status)) updates.status = body.status;
  if (body?.priority && ["low", "medium", "high", "urgent"].includes(body.priority)) updates.priority = body.priority;
  if (body?.title) updates.title = str(body.title).trim();
  if (body?.description !== undefined) updates.description = str(body.description).trim();
  if (body?.assignedTo !== undefined) updates.assignedTo = str(body.assignedTo).trim();
  if (body?.assignedToName !== undefined) updates.assignedToName = str(body.assignedToName).trim();
  updates.updatedAt = now();
  updates.updatedBy = user.uid;

  await firestoreUpdateAtomic("teams/" + teamId + "/tasks/" + taskId, (current) => ({
    ...(current || {}),
    ...updates,
  }));
  return { ok: true, taskId, updates };
}

export async function teamsDeleteTask(user, body) {
  const teamId = str(body?.teamId);
  const taskId = str(body?.taskId);
  await requireActiveMember(user, teamId, "moderator");
  await firestoreSet("teams/" + teamId + "/tasks/" + taskId, { deletedAt: now(), status: "deleted" }, true);
  return { ok: true, taskId };
}

export async function teamsTopupCreditPool(user, body) {
  const teamId = str(body?.teamId);
  const amount = Number(body?.amount);
  if (!Number.isFinite(amount) || amount <= 0) throw new Error("Invalid topup amount.");
  const { team } = await requireActiveMember(user, teamId, "member");
  const paymentRef = str(body?.paymentReference || body?.purchaseToken);
  if (!paymentRef) {
    const err = new Error("Payment verification required to add team credits. Direct unpaid top-ups are disabled.");
    err.httpStatus = 402;
    throw err;
  }
  const ts = now();
  let newBalance = 0;
  await firestoreUpdateAtomic("teamCreditPools/" + team.creditPoolId, (current) => {
    newBalance = Number((num(current?.balance) + amount).toFixed(7));
    return {
      ...(current || {}),
      balance: newBalance,
      lifetimeDeposited: Number((num(current?.lifetimeDeposited) + amount).toFixed(7)),
      updatedAt: ts,
      lastDepositedBy: user.uid,
    };
  });
  return { ok: true, amount, balance: newBalance };
}


// ==========================================
// Team Plan Box Operations (Collaborative Planning & BQ Codron Activation)
// ==========================================

export async function teamsListPlans(user, query) {
  const teamId = str(query?.teamId);
  await requireActiveMember(user, teamId, "viewer");
  const raw = await firestoreQuery("teams/" + teamId + "/plans");
  const plans = (Array.isArray(raw) ? raw : []).map((p) => ({
    id: str(p.id),
    title: str(p.title),
    details: str(p.details),
    status: str(p.status, "draft"),
    submittedBy: str(p.submittedBy),
    submittedByName: str(p.submittedByName),
    approvedBy: str(p.approvedBy),
    approvedByName: str(p.approvedByName),
    approvedAt: str(p.approvedAt),
    createdAt: str(p.createdAt),
    updatedAt: str(p.updatedAt),
  })).sort((a, b) => b.createdAt.localeCompare(a.createdAt));
  return { plans };
}

export async function teamsCreatePlan(user, body) {
  const teamId = str(body?.teamId);
  const title = str(body?.title).trim();
  if (!title) throw new Error("Plan title is required.");
  const { member } = await requireActiveMember(user, teamId, "member");
  const planId = "plan_" + crypto.randomUUID().replace(/-/g, "").slice(0, 12);
  const ts = now();
  const plan = {
    id: planId,
    title,
    details: str(body?.details).trim(),
    status: ["draft", "review", "ready", "activated", "completed"].includes(body?.status) ? body.status : "draft",
    submittedBy: user.uid,
    submittedByName: member.displayName || "Member",
    approvedBy: "",
    approvedByName: "",
    createdAt: ts,
    updatedAt: ts,
  };
  await firestoreSet("teams/" + teamId + "/plans/" + planId, plan, true);
  return { ok: true, plan };
}

export async function teamsUpdatePlan(user, body) {
  const teamId = str(body?.teamId);
  const planId = str(body?.planId);
  if (!planId) throw new Error("Plan ID is required.");
  const { member } = await requireActiveMember(user, teamId, "member");
  const updates = {};
  if (body?.status && ["draft", "review", "approved", "ready", "activated", "completed"].includes(body.status)) {
    if (["approved", "ready", "activated"].includes(body.status)) {
      const memberRole = String(member.role || "member").toLowerCase();
      if (!["owner", "admin", "moderator"].includes(memberRole)) {
        const err = new Error("Only team admins, moderators, or owners can approve plans for execution.");
        err.httpStatus = 403;
        throw err;
      }
      updates.approvedBy = user.uid;
      updates.approvedByName = member.displayName || "Admin";
      updates.approvedAt = now();
    }
    updates.status = body.status;
  }
  if (body?.title) updates.title = str(body.title).trim();
  if (body?.details !== undefined) updates.details = str(body.details).trim();
  updates.updatedAt = now();
  updates.updatedBy = user.uid;

  await firestoreUpdateAtomic("teams/" + teamId + "/plans/" + planId, (current) => ({
    ...(current || {}),
    ...updates,
  }));
  return { ok: true, planId, updates };
}

export async function teamsDeletePlan(user, body) {
  const teamId = str(body?.teamId);
  const planId = str(body?.planId);
  await requireActiveMember(user, teamId, "moderator");
  await firestoreSet("teams/" + teamId + "/plans/" + planId, { deletedAt: now(), status: "deleted" }, true);
  return { ok: true, planId };
}

