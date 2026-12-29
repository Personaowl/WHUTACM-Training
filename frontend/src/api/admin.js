import http from "./http.js";
import { authHeaders } from "./auth.js";

// Admin JSON endpoints share the same response envelope. Binary exports keep their HTTP headers.
async function request(method, path, options = {}) {
  const response = await http.request({ method, url: "/api/admin" + path, headers: authHeaders(), ...options });
  return response.data;
}

export const getSystemSnapshot = signal => request("get", "/system", { signal });
export const getSystemHistory = (range, signal) => request("get", "/system/history", { params: { range }, signal });
export const getAudit = (params, signal) => request("get", "/system/audit", { params, signal });
export const getManagedTasks = signal => request("get", "/system/tasks", { signal });
export const triggerTask = key => request("post", `/system/tasks/${encodeURIComponent(key)}/run`);
export const syncContests = () => request("post", "/contests/sync");
export const contestSyncStatus = signal => request("get", "/contests/sync", { signal });

export const getUserDirectory = () => request("get", "/users");
export const getUserDirectoryAvatars = (ids, signal) => request("get", "/users/avatars", { params: { ids }, signal });
export const adminCreateUser = data => request("post", "/users", { data });
export const changeUserRole = (id, role) => request("put", `/users/${id}/role`, { data: { role } });
export const changeUserMemberType = (id, memberType) => request("put", `/users/${id}/member-type`, { data: { memberType } });
export const updateSchoolProfile = (id, data) => request("patch", `/users/${id}/school-profile`, { data });
export const resetUserPassword = id => request("post", `/users/${id}/reset-password`, { data: {} });

export const pendingProblemLists = () => request("get", "/problem-lists/pending");
export const previewProblemList = id => request("get", `/problem-lists/${id}/preview`);
export const reviewProblemList = (id, data) => request("post", `/problem-lists/${id}/review`, { data });
export const regenerateDaily = () => request("post", "/daily-problem/regenerate", { data: {} });
export function redrawSlot(date, slot, confirm = false) {
  return request("post", "/daily-problem/redraw", { params: { date: date || undefined, slot, confirm }, data: {} });
}

const contestParams = contestId => contestId ? { contestId } : undefined;
export const getAtCoderTrackingSetting = () => request("get", "/atcoder-abc/setting");
export const getAtCoderAbcDashboard = id => request("get", "/atcoder-abc", { params: contestParams(id) });
export const refreshAtCoderAbcDashboard = id =>
  request("post", "/atcoder-abc/refresh", { data: {}, params: contestParams(id), timeout: 120000 });
export const updateAtCoderTrackingSetting = (data, id) =>
  request("patch", "/atcoder-abc/setting", { data, params: contestParams(id) });
export const updateAtCoderExemption = (contestId, userId, data) =>
  request("patch", `/atcoder-abc/${contestId}/members/${userId}/exemption`, { data });

export const getTrainingDashboard = () => request("get", "/training-dashboard");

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
