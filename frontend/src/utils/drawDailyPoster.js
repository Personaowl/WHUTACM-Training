import { POSTER_PAGE_SIZE } from "./dailyPoster.js";

const navy = "#162e50", muted = "#506987", mint = "#007660", blue = "#275ac0", red = "#b43c4c";
const statuses = {
  COMPLETED: ["按时", "✓", mint, "#cff5e8"],
  MAKEUP: ["补交", "补", blue, "#deebff"],
  INCOMPLETE: ["漏交", "×", red, "#ffe5e8"],
  IN_PROGRESS: ["待完成", "待", "#8e580b", "#ffefcc"],
  UPCOMING: ["未到", "–", "#758aa6", "#eef2f8"],
};
const dateLabel = s => s.replaceAll("-", ".");
const weekDays = ["一", "二", "三", "四", "五", "六", "日"];

// Draw in logical pixels and scale independently from the viewport and device pixel ratio.
export function drawDailyPoster(canvas, data, page) {
  const { dates, rows, done, total, scope } = data;
  const start = page * POSTER_PAGE_SIZE;
  const batch = rows.slice(start, start + POSTER_PAGE_SIZE);
  const pages = Math.ceil(rows.length / POSTER_PAGE_SIZE);
  const height = 568 + batch.length * 62;
  const scale = Math.min(2, 8100 / height);
  canvas.width = Math.round(720 * scale);
  canvas.height = Math.round(height * scale);
  const ctx = canvas.getContext("2d");
  ctx.scale(scale, scale);
  ctx.textBaseline = "middle";
  function box(x, y, w, h, r, color) {
    ctx.beginPath();
    ctx.roundRect(x, y, w, h, r);
    ctx.fillStyle = color;
    ctx.fill();
  }
  function text(value, x, y, size, color, weight = 500, align = "left", width) {
    ctx.font = `${weight} ${size}px "Segoe UI", "Microsoft YaHei", "PingFang SC", sans-serif`;
    ctx.fillStyle = color;
    ctx.textAlign = align;
    let label = String(value);
    if (width && ctx.measureText(label).width > width) {
      const letters = Array.from(label);
      while (letters.length && ctx.measureText(letters.join("") + "…").width > width) letters.pop();
      label = letters.join("") + "…";
    }
    ctx.fillText(label, x, y);
  }
  function arc(radius, fraction, color, thickness) {
    ctx.beginPath();
    ctx.arc(589, 136, radius, -Math.PI / 2, Math.PI * (2 * fraction - .5));
    ctx.lineWidth = thickness;
    ctx.strokeStyle = color;
    ctx.stroke();
  }
  box(0, 0, 720, height, 0, "#eef4fd");
  const sky = ctx.createLinearGradient(0, 0, 710, 275);
  sky.addColorStop(0, "#0d203e");
  sky.addColorStop(.6, "#19498d");
  sky.addColorStop(1, "#12687b");
  box(0, 0, 720, 288, 0, sky);
  ctx.save();
  ctx.clip();
  for (const r of [111, 147, 186, 228, 283]) arc(r, 1, "#b5e3ff2b", 1.25);
  for (let i = 0; i < 48; i++) {
    const x = 318 + (i * 107) % 406, y = 9 + (i * i * 23) % 220;
    if (Math.hypot(x - 589, y - 136) > 90) box(x, y, 3, 3, 1.5, "#d3faff88");
  }
  for (const [x, y] of [[454, 75], [388, 180], [672, 40]]) {
    box(x - 7, y, 16, 2, 1, "#bcf7ff");
    box(x, y - 7, 2, 16, 1, "#bcf7ff");
  }
  ctx.restore();
  text("WHUT-ACM   /   训练播报", 40, 44, 21, "#9ff4e6", 700);
  text("每日一题 · 周报", 38, 106, 46, "#ffffff", 800);
  text(dateLabel(dates[0]) + "  —  " + dateLabel(dates[6]), 40, 162, 24, "#daeaff", 600);
  text(`${scope}   /   ${rows.length} 人   ·   截至 ${data.stop.slice(5).replace("-", ".")}`,
    40, 204, 21, "#c6ddfa");
  ctx.lineCap = "round";
  arc(78, 1, "#ffffff33", 10);
  if (done) arc(78, done / total, "#81f5d1", 10);
  text(total ? Math.round(done / total * 100) + "%" : "—", 589, 122, 38, "#ffffff", 800, "center");
  text("完成率", 589, 161, 20, "#caf7f2", 600, "center");
  box(24, 245, 672, 110, 21, "#dce7f7");
  box(24, 240, 672, 110, 21, "#ffffff");
  const metrics = [["按时", data.onTime, mint], ["补交", data.makeup, blue],
    ["漏交", data.missing, red], ["待完成", data.pending, navy]];
  metrics.forEach(([label, count, ink], i) => {
    const x = 108 + i * 168;
    if (i) box(x - 84, 264, 1.5, 62, 0, "#e0e9f6");
    text(count, x, 280, 34, ink, 750, "center");
    text(label, x, 320, 21, muted, 550, "center");
  });
  const end = 462 + batch.length * 62;
  text("完成明细", 32, 391, 26, navy, 750);
  text(`已完成  ${done} / ${total} 人天`, 684, 392, 21, muted, 600, "right");
  box(24, 422, 672, end - 410, 17, "#ffffff");
  const center = i => 261 + i * 51;
  text("成员", 48, 446, 20, muted, 650);
  weekDays.forEach((label, i) =>
    text(label, center(i), 446, 20, muted, 650, "center"));
  text("天数", 634, 446, 20, muted, 650, "center");
  batch.forEach((row, i) => {
    const y = 497 + 62 * i;
    box(42, y - 31, 636, 1, 0, "#e1eaf6");
    text(row.name, 46, row.id ? y - 10 : y, 22, navy, 650, "left", 183);
    if (row.id) text("#" + row.id, 46, y + 14, 16, muted);
    row.cells.forEach((value, j) => {
      const x = center(j);
      const [, mark, ink, bg] = statuses[value];
      box(x - 20, y - 20, 40, 40, 10, bg);
      text(mark, x, y, 22, ink, 700, "center");
    });
    text(row.done, 634, y, 25, navy, 750, "center");
  });
  Object.values(statuses).forEach(([label, mark, ink], i) => {
    text(mark + " " + label, [45, 169, 296, 425, 588][i], end + 43, 19, ink, 600);
  });
  text("每人每天最多计一次，未到日期不计入完成率。", 36, end + 82, 19, muted);
  if (pages > 1) text(`${page + 1} / ${pages}`, 681, end + 82, 19, muted, 600, "right");
}
