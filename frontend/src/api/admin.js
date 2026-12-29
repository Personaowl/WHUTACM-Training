import http from "./http";
import { authHeaders } from "./auth";

const CONTEST_SYNC = "/api/admin/contests/sync";

export async function getSystemSnapshot(signal) {
  return (await http.get("/api/admin/system", { headers: authHeaders(), signal })).data;
}

export async function getSystemHistory(range, signal) {
  return (await http.get("/api/admin/system/history", { params: { range }, headers: authHeaders(), signal })).data;
}

export async function syncContests() {
  return (await http.post(CONTEST_SYNC, null, { headers: authHeaders() })).data;
}

export async function contestSyncStatus(signal) {
  return (await http.get(CONTEST_SYNC, { headers: authHeaders(), signal })).data;
}

export async function getUserDirectory() {
  return (await http.get("/api/admin/users", { headers: authHeaders() })).data;
}

export async function getUserDirectoryAvatars(ids, signal) {
  return (await http.get("/api/admin/users/avatars", { headers: authHeaders(), params: { ids }, signal })).data;
}

export async function adminCreateUser(payload) {
  const res = await http.post("/api/admin/users", payload, { headers: authHeaders() });
  return res.data;
}

export async function changeUserRole(userId, role) {
  const res = await http.put(
    `/api/admin/users/${userId}/role`,
    { role },
    { headers: authHeaders() }
  );
  return res.data;
}

export async function getAudit(params, signal) {
  return (await http.get("/api/admin/system/audit", { params, headers: authHeaders(), signal })).data;
}

export async function getManagedTasks(signal) {
  return (await http.get("/api/admin/system/tasks", { headers: authHeaders(), signal })).data;
}

export async function triggerTask(key) {
  return (await http.post("/api/admin/system/tasks/" + encodeURIComponent(key) + "/run", null, { headers: authHeaders() })).data;
}

export async function updateSchoolProfile(userId, fields) {
  const res = await http.patch(`/api/admin/users/${userId}/school-profile`, fields, { headers: authHeaders() });
  return res.data;
}

export async function changeUserMemberType(userId, memberType) {
  const res = await http.put(
    `/api/admin/users/${userId}/member-type`,
    { memberType },
    { headers: authHeaders() }
  );
  return res.data;
}

export async function resetUserPassword(userId) {
  const res = await http.post(
    `/api/admin/users/${userId}/reset-password`,
    {},
    { headers: authHeaders() }
  );
  return res.data;
}

export async function pendingProblemLists() {
  return (await http.get("/api/admin/problem-lists/pending", { headers: authHeaders() })).data;
}

export async function previewProblemList(id) {
  return (await http.get(`/api/admin/problem-lists/${id}/preview`, { headers: authHeaders() })).data;
}

export async function reviewProblemList(id, decision) {
  return (await http.post(`/api/admin/problem-lists/${id}/review`, decision, { headers: authHeaders() })).data;
}

export async function regenerateDaily() {
  const res = await http.post(
    "/api/admin/daily-problem/regenerate",
    {},
    { headers: authHeaders() }
  );
  return res.data;
}

export async function redrawSlot(date, slot, confirm = false) {
  const params = new URLSearchParams({ slot, confirm: String(confirm) });
  if (date) params.set("date", date);
  const res = await http.post(
    `/api/admin/daily-problem/redraw?${params}`,
    {},
    { headers: authHeaders() }
  );
  return res.data;
}

export async function getRoles() {
  const res = await http.get("/api/roles", { headers: authHeaders() });
  return res.data;
}

export async function getTrainingDashboard() {
  const res = await http.get("/api/admin/training-dashboard", {
    headers: authHeaders(),
  });
  return res.data;
}

export async function exportTrainingDashboard(payload, week, { activeOnly } = {}) {
  const options = {
    headers: authHeaders(),
    responseType: "blob",
    timeout: 120000,
  };
  const res = week
    ? await http.get("/api/admin/training-dashboard/weekly-export", { ...options, params: { week, activeOnly } })
    : await http.post("/api/admin/training-dashboard/export", payload, options);
  if (res.status !== 200 || res.data?.type?.includes("json")) {
    throw Object.assign(new Error("导出失败"), { response: res });
  }
  const disposition = res.headers?.["content-disposition"] || "";
  const encoded = disposition.match(/filename\*=UTF-8''([^;]+)/i)?.[1];
  let filename = "WHUT-ACM_现役队员训练数据.xlsx";
  if (encoded) {
    try {
      filename = decodeURIComponent(encoded);
    } catch {
      filename = encoded;
    }
  }
  return { blob: res.data, filename };
}

export async function getAtCoderTrackingSetting() {
  const res = await http.get("/api/admin/atcoder-abc/setting", { headers: authHeaders() });
  return res.data;
}

export async function getAtCoderAbcDashboard(contestId) {
  const res = await http.get("/api/admin/atcoder-abc", {
    headers: authHeaders(),
    params: contestId ? { contestId } : undefined,
  });
  return res.data;
}

export async function refreshAtCoderAbcDashboard(contestId) {
  const res = await http.post("/api/admin/atcoder-abc/refresh", {}, {
    headers: authHeaders(),
    params: contestId ? { contestId } : undefined,
    timeout: 120000,
  });
  return res.data;
}

export async function updateAtCoderTrackingSetting(payload, contestId) {
  const res = await http.patch("/api/admin/atcoder-abc/setting", payload, {
    headers: authHeaders(),
    params: contestId ? { contestId } : undefined,
  });
  return res.data;
}

export async function updateAtCoderExemption(contestId, userId, payload) {
  const res = await http.patch(
    `/api/admin/atcoder-abc/${contestId}/members/${userId}/exemption`,
    payload,
    { headers: authHeaders() }
  );
  return res.data;
}
