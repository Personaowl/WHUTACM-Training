export function summarizeProbes({ probes, passed }) {
  let total = 0, failed = 0;
  const states = probes.map((count, i) => {
    const ok = passed[i];
    if (!Number.isInteger(count) || count <= 0 || !Number.isInteger(ok) || ok < 0 || ok > count) return "missing";
    total += count;
    failed += count - ok;
    return count === ok ? "ok" : "failed";
  });
  return { states, total, failed };
}

export function plotSeries(values, percent) {
  const samples = values.filter(Number.isFinite);
  if (!samples.length) return null;
  const peak = Math.max(...samples);
  const max = percent ? 100 : Math.max(1, Math.ceil(peak * 1.1));
  const segments = [];
  let segment;
  values.forEach((value, i) => {
    if (!Number.isFinite(value)) {
      segment = null;
      return;
    }
    if (!segment) {
      segment = [];
      segments.push(segment);
    }
    segment.push([1000 * (i + 0.5) / values.length, 150 - 150 * value / max]);
  });
  return { peak, max, segments };
}
