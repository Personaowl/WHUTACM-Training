export const THEME_STORAGE_KEY = "whut-acm:theme";

// Preview colors are representative samples of the nav, canvas, and action fill.
export const THEME_PRESETS = [
  { id: "light", name: "晴空", description: "经典浅蓝 · 日间", preview: ["#10223a", "#f5f8fc", "#225bb7"] },
  { id: "dark", name: "星夜", description: "深海蓝 · 夜间", preview: ["#070e1a", "#151f32", "#4c78bd"] },
  { id: "forest", name: "松雾", description: "松石绿 · 日间", preview: ["#16332d", "#eff7f3", "#206653"] },
  { id: "blush", name: "樱雾", description: "浅樱粉 · 日间", preview: ["#492d43", "#fff4f7", "#98477a"] },
  { id: "sand", name: "暖砂", description: "米白与陶棕 · 日间", preview: ["#392920", "#fbf5eb", "#965028"] },
  { id: "dusk", name: "暮紫", description: "低饱和烟紫 · 夜间", preview: ["#1f182b", "#211b2e", "#76529d"] },
];

export function normalizeTheme(value) {
  return THEME_PRESETS.find(({ id }) => id === value)?.id ?? "light";
}
