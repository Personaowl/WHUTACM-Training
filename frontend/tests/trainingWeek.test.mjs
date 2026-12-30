import assert from "node:assert/strict";
import { test } from "node:test";
import { mondayOf, shiftWeek } from "../src/utils/trainingWeek.js";
import { trainingSummary, weeklyRoster } from "../src/utils/trainingSummary.js";
import { dailyPoster } from "../src/utils/dailyPoster.js";

test("poster and dashboard filter the current roster without mutating private records", () => {
  const member = {
    userId: 7, displayName: "实名同学", realName: "实名", memberType: "ACTIVE_TEAM",
    username: "abc@example.com", college: "学院", className: "班级", explanation: { content: "请假" },
    days: ["COMPLETED", "MAKEUP", "INCOMPLETE", "IN_PROGRESS", "UPCOMING", "UPCOMING", "UPCOMING"]
      .map((status, i) => ({ status, date: "2026-12-0" + (i + 1), midCompleted: i === 1, score: 0 })),
  };
  const report = { members: [member, { ...member, userId: 8, memberType: "REGULAR" }], today: "2026-12-04", weekEnd: "2026-12-07" };
  const week = dailyPoster(report, { activeOnly: true });
  const enriched = dailyPoster(report, { activeOnly: true, stats: {
    8: { solved: 88 }, 7: { solved: 5, contests: 0, highest: 1600, activeDays: 2, realName: "实名", partial: true },
  } });
  assert.deepEqual(enriched.rows[0].summary, {
    solved: 5, contests: 0, activeDays: 2, partial: true, missingBoards: false,
  });
  assert.equal(enriched.rows.length, 1);
  assert.equal(enriched.done, week.done);
  assert.doesNotMatch(JSON.stringify(enriched), /实名|example|学院|班级|请假/);
  assert.equal(week.rows[0].summary.solved, null);
  assert.equal(week.rows[0].name, "成员 #7");
  const roster = weeklyRoster(report.members, true);
  assert.equal(roster.length, 1);
  assert.equal(roster[0].realName, "实名");
  assert.equal(roster[0].username, "abc@example.com");
  assert.deepEqual([week.done, week.total, week.onTime, week.makeup, week.missing, week.pending], [2, 4, 1, 1, 1, 1]);
  assert.doesNotMatch(JSON.stringify(week), /实名|example|学院|班级|请假/);
  const named = dailyPoster(report, { showNames: true });
  assert.equal(named.done, 4);
  assert.equal(named.rows[0].name, "实名");
  assert.deepEqual(dailyPoster(report, { activeOnly: true }), week);
  assert.deepEqual(named.rows.map(row => row.id), [7, 8]);
  assert.deepEqual(week.rows[0].cells, member.days.map(day => day.status));
  assert.equal(dailyPoster({ ...report, members: [] }, {}).rows.length, 0);
});

test("weekly breakdown separates missed, upcoming, makeup, exempt and pending review", () => {
  const stats = trainingSummary([{
    days: ["COMPLETED", "MAKEUP", "INCOMPLETE", "IN_PROGRESS", "UPCOMING"].map((status, i) => ({
      status, date: "2026-12-0" + (i + 1), score: i === 0 ? 1200 : 0,
      makeupCount: i === 0 ? 2 : i === 1 ? 3 : 0,
    })),
    contestStatus: "EXEMPT", effectiveStatus: "IN_PROGRESS", explanation: { reviewStatus: "PENDING" },
  }]);
  assert.deepEqual([stats.onTime, stats.makeup, stats.missing, stats.pending], [1, 1, 1, 1]);
  assert.deepEqual(stats.rows[0].missing, ["12-03"]);
  assert.equal(stats.rows[0].points, 1200);
  assert.equal(stats.rows[0].makeupCount, 5);
  assert.deepEqual([stats.abc, stats.exemptABC, stats.complete, stats.review], [0, 1, 0, 1]);
  assert.equal(trainingSummary([]).missing, 0);
});

test("weeks run Monday to Sunday including the Sunday year boundary", () => {
  assert.equal(mondayOf("2027-01-03"), "2026-12-28");
  assert.equal(mondayOf("2027-01-04"), "2027-01-04");
  assert.equal(mondayOf("2026-10-15"), "2026-10-12");
});

test("week navigation crosses years and leap-day months without local timezone shifts", () => {
  assert.equal(shiftWeek("2026-12-28", 1), "2027-01-04");
  assert.equal(shiftWeek("2024-03-04", -1), "2024-02-26");
  assert.equal(shiftWeek("2026-10-15", -1), "2026-10-05");
});

test("invalid or temporarily empty date inputs do not create a training week", () => {
  for (const input of [
    "",
    null,
    undefined,
    "2026-02-30",
    "2026-13-01",
    "bad-date",
  ]) {
    assert.equal(mondayOf(input), "");
    assert.equal(shiftWeek(input, 1), "");
  }
});
