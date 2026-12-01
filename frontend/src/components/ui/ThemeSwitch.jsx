import { useEffect, useState } from "react";
import { flushSync } from "react-dom";
import { Moon, Sun } from "lucide-react";

const STORAGE_KEY = "whut-acm:theme";
const isDark = () => document.documentElement.dataset.theme === "dark";

export default function ThemeSwitch() {
  const [dark, setDark] = useState(isDark);

  useEffect(() => {
    function syncPreference(event) {
      if (event.key !== STORAGE_KEY && event.key !== null) return;
      const next = event.newValue === "dark";
      document.documentElement.dataset.theme = next ? "dark" : "light";
      setDark(next);
    }
    window.addEventListener("storage", syncPreference);
    return () => window.removeEventListener("storage", syncPreference);
  }, []);

  function toggle() {
    const update = () => {
      const next = !isDark();
      const theme = next ? "dark" : "light";
      document.documentElement.dataset.theme = theme;
      setDark(next);
      try {
        localStorage.setItem(STORAGE_KEY, theme);
      } catch {
        // The toggle still works for this visit.
      }
    };
    if (typeof document.startViewTransition === "function" && !window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      document.startViewTransition(() => flushSync(update));
    } else update();
  }

  return <button type="button" className="theme-switch" onClick={toggle} aria-label="夜间模式"
    aria-pressed={dark} title={dark ? "切换到日间模式" : "切换到夜间模式"}>
    <span className="theme-switch-track" aria-hidden="true">
      <span className="theme-switch-thumb" />
      <Sun className="theme-switch-sun" size={16} />
      <Moon className="theme-switch-moon" size={16} />
    </span>
  </button>;
}
