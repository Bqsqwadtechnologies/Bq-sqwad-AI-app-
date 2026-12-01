/**
 * Single entry for index.js — returns a Response if path matched, else null.
 */
import {
  teamsCreate,
  teamsCheckUsername,
  teamsSearch,
  teamsListMine,
  teamsGet,
  teamsJoin,
  teamsApproveMember,
  teamsSetMemberRole,
  teamsAddMember,
  teamsListTasks,
  teamsCreateTask,
  teamsUpdateTask,
  teamsDeleteTask,
  teamsListPlans,
  teamsCreatePlan,
  teamsUpdatePlan,
  teamsDeletePlan,
  teamsTopupCreditPool,
  teamsLeave,
  teamsListMembers,
  teamsSetMemberSpendLimit,
  teamsListProjects,
  teamsListMessages,
  teamsPostMessage,
  teamsAskAi,
  teamsSeedWhite,
  teamsListMemory,
  teamsAddMemory,
  teamsUpdateMemory,
  teamsDeleteMemory,
} from "./teams-sqwad-native.js";

export async function handleTeamsSqwadRoutes(url, request, env, deps) {
  const { verifyFirebaseUser, json } = deps;
  const path = url.pathname;
  const method = request.method;

  async function body() {
    return request.json().catch(() => ({}));
  }

  function queryParams() {
    try {
      return Object.fromEntries(url.searchParams);
    } catch {
      return {};
    }
  }

  try {
    if (path === "/native/teams/username/check" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsCheckUsername(u, await body()));
    }
    if (path === "/native/teams/create" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsCreate(u, await body()));
    }
    if (path === "/native/teams/search" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsSearch(u, await body()));
    }
    if (path === "/native/teams/mine" && method === "GET") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsListMine(u));
    }
    if (path === "/native/teams/get" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsGet(u, await body(), deps));
    }
    if (path === "/native/teams/join" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsJoin(u, await body()));
    }
    if (path === "/native/teams/tasks/list" && (method === "GET" || method === "POST")) {
      const u = await verifyFirebaseUser(request);
      const q = method === "GET" ? queryParams() : await body();
      return json(await teamsListTasks(u, q));
    }
    if (path === "/native/teams/tasks/create" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsCreateTask(u, await body()));
    }
    if (path === "/native/teams/tasks/update" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsUpdateTask(u, await body()));
    }
    if (path === "/native/teams/tasks/delete" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsDeleteTask(u, await body()));
    }
    if (path === "/native/teams/plans/list" && (method === "GET" || method === "POST")) {
      const u = await verifyFirebaseUser(request);
      const q = method === "GET" ? queryParams() : await body();
      return json(await teamsListPlans(u, q));
    }
    if (path === "/native/teams/plans/create" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsCreatePlan(u, await body()));
    }
    if (path === "/native/teams/plans/update" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsUpdatePlan(u, await body()));
    }
    if (path === "/native/teams/plans/delete" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsDeletePlan(u, await body()));
    }
    if (path === "/native/teams/credits/topup" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsTopupCreditPool(u, await body()));
    }
    if ((path === "/native/teams/member/role" || path === "/native/teams/role") && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsSetMemberRole(u, await body()));
    }
    if (path === "/native/teams/member/add" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsAddMember(u, await body()));
    }
    if (path === "/native/teams/approve" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsApproveMember(u, await body()));
    }
    if (path === "/native/teams/leave" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsLeave(u, await body()));
    }
    if (path === "/native/teams/members" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsListMembers(u, await body()));
    }
    if (path === "/native/teams/member/spend-limit" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsSetMemberSpendLimit(u, await body()));
    }
    if (path === "/native/teams/approve-member" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsApproveMember(u, await body()));
    }
    if (path === "/native/teams/projects" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsListProjects(u, await body()));
    }
    if (path === "/native/teams/messages" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsListMessages(u, await body()));
    }
    if (path === "/native/teams/post-message" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsPostMessage(u, await body(), deps));
    }
    if (path === "/native/teams/ask-ai" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsAskAi(u, await body(), env, deps));
    }
    if (path === "/native/teams/seed-white" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsSeedWhite(u));
    }
    if (path === "/native/teams/memory" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsListMemory(u, await body()));
    }
    if (path === "/native/teams/memory/add" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsAddMemory(u, await body()));
    }
    if (path === "/native/teams/memory/update" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsUpdateMemory(u, await body()));
    }
    if (path === "/native/teams/memory/delete" && method === "POST") {
      const u = await verifyFirebaseUser(request);
      return json(await teamsDeleteMemory(u, await body()));
    }
  } catch (e) {
    const status = e.httpStatus || 500;
    const message = e.message || "Team request failed";
    return json({ error: message }, status);
  }
  return null;
}
