import { POSTER_PAGE_SIZE } from "./dailyPoster.js";

const mint = "#087156", blue = "#2d58b7", red = "#ae3646";
const statuses = {
  COMPLETED: ["按时", "✓", mint, "#cff5e8"],
  MAKEUP: ["补交", "✓", blue, "#deebff"],
  INCOMPLETE: ["漏交", "×", red, "#ffe5e8"],
  IN_PROGRESS: ["待完成", "?", "#805800", "#ffed99"],
  UPCOMING: ["未到", "–", "#617189", "#eef2f8"],
};
const dateLabel = s => s.replaceAll("-", ".");
const weekDays = ["一", "二", "三", "四", "五", "六", "日"];

// Draw in logical pixels and scale independently from the viewport and device pixel ratio.
export function drawDailyPoster(canvas, data, page) {
  const { dates, rows, done, total, scope } = data;
  const start = page * POSTER_PAGE_SIZE;
  const batch = rows.slice(start, start + POSTER_PAGE_SIZE);
  const pages = Math.ceil(rows.length / POSTER_PAGE_SIZE);
  const rowHeight = 114;
  const height = 584 + batch.length * rowHeight;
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
    ctx.font = `${weight} ${size}px -apple-system, "Segoe UI", "PingFang SC", "Microsoft YaHei UI", sans-serif`;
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
    ctx.arc(592, 110, radius, -Math.PI / 2, Math.PI * (2 * fraction - .5));
    ctx.lineWidth = thickness;
    ctx.strokeStyle = color;
    ctx.stroke();
  }
  // Fixed light sRGB palette for sharing, independent of the viewer's site theme.
  const ink = "#19263b", secondary = "#51627a", accent = "#325bd0";
  const totalLabel = total ? Math.round(100 * done / total) + "%" : "—";
  const sky = ctx.createLinearGradient(0, 0, 720, 275);
  sky.addColorStop(0, "#f1f6ff");
  sky.addColorStop(.52, "#e5efff");
  sky.addColorStop(1, "#eae6ff");
  box(0, 0, 720, height, 0, "#f1f4fa");
  box(0, 0, 720, 262, 0, sky);
  // Soft overlapping hills, kept behind the header and progress dial.
  for (const [dy, color] of [[0, "#bccaff55"], [32, "#ffffff82"]]) {
    ctx.fillStyle = color;
    ctx.beginPath();
    ctx.moveTo(0, 220 + dy);
    ctx.bezierCurveTo(330, 230 + dy, 340, 96 + dy, 532, 149 + dy);
    ctx.bezierCurveTo(615, 175 + dy, 670, 135 + dy, 720, 90 + dy);
    ctx.lineTo(720, 262);
    ctx.lineTo(0, 262);
    ctx.fill();
  }
  text("WHUT–ACM     /     WEEKLY", 39, 43, 18, accent, 700);
  text("周训练报告", 37, 96, 44, ink, 750);
  text(dateLabel(dates[0]) + "   —   " + dateLabel(dates[6]), 40, 144, 23, ink, 550);
  text(scope + "  ·  " + rows.length + " 人     截至 " + data.stop.slice(5).replace("-", "."), 40, 181, 19, secondary);
  ctx.lineCap = "round";
  arc(72, 1, "#ffffffc9", 11);
  if (done) {
    const fill = ctx.createLinearGradient(530, 34, 690, 175);
    fill.addColorStop(0, "#4778f6");
    fill.addColorStop(1, "#7760db");
    arc(72, done / total, fill, 11);
  }
  text(totalLabel, 592, 97, 35, ink, 750, "center");
  text("打卡率", 592, 132, 18, secondary, 550, "center");
  function panel(top, h) {
    ctx.save();
    ctx.shadowColor = "#2d498612";
    ctx.shadowBlur = 20 * scale;
    ctx.shadowOffsetY = 6 * scale;
    box(24, top, 672, h, 24, "#ffffff");
    ctx.restore();
  }
  panel(215, 106);
  const metrics = [data.onTime, data.makeup, data.missing, data.pending];
  metrics.forEach((value, i) => {
    const [label, mark, color, bg] = Object.values(statuses)[i];
    const x = 108 + i * 168;
    if (i) box(x - 84, 239, 1, 58, 0, "#e5eaf3");
    const markX = x - (label.length === 3 ? 41 : 31);
    box(markX - 13, 234, 26, 26, 9, bg);
    text(mark, markX, 247, 17, color, 700, "center");
    text(label, x + 17, 247, 19, secondary, 550, "center");
    text(value, x, 287, 32, ink, 700, "center");
  });
  text("每日一题", 34, 359, 25, ink, 700);
  text("完成 " + done + " / " + total + " 人天", 685, 360, 19, secondary, 550, "right");
  const top = 450, end = top + batch.length * rowHeight;
  panel(388, end - 388);
  const center = i => 270 + i * 51;
  text("成员", 46, 419, 19, secondary, 600);
  weekDays.forEach((label, i) => text(label, center(i), 419, 19, secondary, 600, "center"));
  text("天数", 636, 419, 19, secondary, 600, "center");
  batch.forEach((row, i) => {
    const y = top + rowHeight * i;
    box(44, y, 632, 1, 0, "#dfe6f0");
    text(row.name, 45, y + (row.id ? 23 : 34), 22, ink, 650, "left", 191);
    if (row.id) text("#" + row.id, 45, y + 48, 16, secondary);
    row.cells.forEach((value, j) => {
      const [, mark, color, bg] = statuses[value];
      box(center(j) - 20, y + 14, 40, 40, 13, bg);
      text(mark, center(j), y + 34, 22, color, 700, "center");
    });
    text(row.done, 636, y + 34, 26, ink, 700, "center");
    const { solved, contests, activeDays, partial, missingBoards } = row.summary;
    const stats = [["CF 通过题数", solved, partial], ["参赛场次", contests, missingBoards],
      ["活跃天数", activeDays, partial]];
    box(42, y + 65, 636, 36, 11, "#f3f6fc");
    stats.forEach(([label, value, incomplete], j) => {
      const columnWidth = 636 / stats.length;
      const x = 42 + j * columnWidth;
      if (j) box(x, y + 74, 1, 18, 0, "#d8e0ee");
      text(label, x + 20, y + 83, 17, secondary);
      const count = value == null ? "—" : String(value) + (incomplete ? "*" : "");
      text(count, x + columnWidth - 20, y + 83, 19, value == null ? secondary : accent, 650, "right");
    });
  });
  text("打卡率含补交，未到日期不计入。灰色短线表示未到。", 36, end + 34, 17, secondary);
  text("小结仅供参考：参赛场次统计 CF 与 AtCoder，另两项仅统计 CF。", 36, end + 66, 17, secondary);
  text("— 暂无数据      * 记录不完整", 36, end + 98, 17, secondary);
  if (pages > 1) text((page + 1) + " / " + pages, 681, end + 98, 17, secondary, 600, "right");
}
