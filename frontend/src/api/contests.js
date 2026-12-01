import http from "./http";
import { authHeaders } from "./auth";

export async function getUpcomingContests() {
  const res = await http.get("/api/contests/upcoming", {
    headers: authHeaders(),
  });
  return res.data;
}

const TEAM_CONTESTS = "/api/team-training-contests";

export async function getTeamTrainingContests(page, signal) {
  const res = await http.get(TEAM_CONTESTS, { headers: authHeaders(), params: { page }, signal });
  return res.data;
}

export async function saveTeamTrainingContest(id, draft) {
  const config = { headers: authHeaders() };
  const res = id == null
    ? await http.post(TEAM_CONTESTS, draft, config)
    : await http.put(TEAM_CONTESTS + "/" + id, draft, config);
  return res.data;
}

export async function deleteTeamTrainingContest(id) {
  const res = await http.delete(TEAM_CONTESTS + "/" + id, { headers: authHeaders() });
  return res.data;
}

export async function getTeamTrainingResources(id, signal) {
  return (await http.get(TEAM_CONTESTS + "/" + id + "/resources", { headers: authHeaders(), signal })).data;
}

export async function getTeamTrainingAttendance(id, signal) {
  return (await http.get(TEAM_CONTESTS + "/" + id + "/attendance", { headers: authHeaders(), signal })).data;
}

export async function syncTeamTrainingStandings(id) {
  return (await http.post(TEAM_CONTESTS + "/" + id + "/standings/sync", null,
    { headers: authHeaders(), timeout: 40000 })).data;
}

export async function uploadTeamTrainingFile(id, file, isStandings = false) {
  const form = new FormData();
  form.append("file", file);
  const path = isStandings ? "/standings/import" : "/editorials";
  return (await http.post(TEAM_CONTESTS + "/" + id + path, form, { headers: authHeaders() })).data;
}

export async function downloadTeamTrainingEditorial(id, fileId) {
  return http.get(TEAM_CONTESTS + "/" + id + "/editorials/" + fileId + "/download", {
    headers: authHeaders(), responseType: "blob",
  });
}

export async function removeTeamTrainingEditorial(id, fileId) {
  return (await http.delete(TEAM_CONTESTS + "/" + id + "/editorials/" + fileId, { headers: authHeaders() })).data;
}
