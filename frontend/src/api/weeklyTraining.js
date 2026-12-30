import http from "./http";
import { authHeaders } from "./auth";

export async function getWeeklyTraining(week, admin = false) {
  const response = await http.get(
    admin ? "/api/admin/weekly-training" : "/api/weekly-training/me",
    {
      headers: authHeaders(),
      params: week ? { week } : undefined,
    },
  );
  return response.data;
}

export async function getPosterStats(week, activeOnly, signal) {
  const { data } = await http.get("/api/admin/weekly-training/poster", {
    headers: authHeaders(), params: { week, activeOnly }, signal,
  });
  if (data.code !== 200 || !data.data) throw new Error("读取周报小结失败");
  return data.data;
}

export async function getWeeklyReview(week, signal) {
  const { data } = await http.get("/api/weekly-training/me/review", {
    headers: authHeaders(), params: { week }, signal,
  });
  if (data.code !== 200 || !data.data) throw new Error(data.message || "小结加载失败");
  return data.data;
}

export async function submitWeeklyExplanation(week, payload) {
  const response = await http.post(
    "/api/weekly-training/me/explanation",
    payload,
    {
      headers: authHeaders(),
      params: { week },
    },
  );
  return response.data;
}

export async function reviewWeeklyTraining(week, userId, payload) {
  const response = await http.post(
    `/api/admin/weekly-training/${userId}/review`,
    payload,
    {
      headers: authHeaders(),
      params: { week },
    },
  );
  return response.data;
}
