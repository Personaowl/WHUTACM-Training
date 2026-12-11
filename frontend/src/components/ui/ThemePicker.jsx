import { useEffect, useRef, useState } from "react";
import { flushSync } from "react-dom";
import * as Dropdown from "@radix-ui/react-dropdown-menu";
import { Check, ChevronDown, Palette } from "lucide-react";
import { normalizeTheme, THEME_PRESETS, THEME_STORAGE_KEY } from "../../utils/themePreference";

export default function ThemePicker() {
  const [theme, setTheme] = useState(() => normalizeTheme(document.documentElement.dataset.theme));
  const changeId = useRef(0);
  const active = THEME_PRESETS.find(({ id }) => id === theme);

  useEffect(() => {
    function syncPreference(event) {
      if (event.storageArea !== window.localStorage || (event.key !== THEME_STORAGE_KEY && event.key !== null)) return;
      changeId.current++;
      const next = normalizeTheme(event.newValue);
      document.documentElement.dataset.theme = next;
      setTheme(next);
    }
    window.addEventListener("storage", syncPreference);
    return () => window.removeEventListener("storage", syncPreference);
  }, []);

  function selectTheme(value) {
    const next = normalizeTheme(value);
    if (next === theme) return;
    const selection = ++changeId.current;
    const update = () => {
      if (selection !== changeId.current) return;
      document.documentElement.dataset.theme = next;
      setTheme(next);
      try {
        localStorage.setItem(THEME_STORAGE_KEY, next);
      } catch {
        // Keep the active theme for this page even when storage is unavailable.
      }
    };
    if (typeof document.startViewTransition === "function" && !window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      document.startViewTransition(() => flushSync(update));
    } else update();
  }

  return (
    <Dropdown.Root modal={false}>
      <Dropdown.Trigger asChild>
        <button type="button" className="theme-picker-trigger" aria-label={`配色主题：${active.name}`}>
          <Palette size={18} aria-hidden="true" />
          <span className="theme-picker-current">{active.name}</span>
          <ChevronDown className="theme-picker-chevron" size={14} aria-hidden="true" />
        </button>
      </Dropdown.Trigger>
      <Dropdown.Portal>
        <Dropdown.Content aria-label="配色主题" className="dropdown-content theme-picker-menu" sideOffset={8} align="end" collisionPadding={12}>
          <Dropdown.Label className="theme-picker-heading">
            <strong>配色主题</strong>
            <span>当前浏览器会记住你的选择</span>
          </Dropdown.Label>
          <Dropdown.RadioGroup value={theme} onValueChange={selectTheme}>
            {THEME_PRESETS.map(({ id, name, description, preview }) => (
              <Dropdown.RadioItem key={id} value={id} textValue={name} className="theme-picker-option">
                <span className="theme-picker-swatch" aria-hidden="true">
                  {preview.map((color) => <i key={color} style={{ backgroundColor: color }} />)}
                </span>
                <span className="theme-picker-copy"><strong>{name}</strong><small>{description}</small></span>
                <Dropdown.ItemIndicator className="theme-picker-check"><Check size={17} aria-hidden="true" /></Dropdown.ItemIndicator>
              </Dropdown.RadioItem>
            ))}
          </Dropdown.RadioGroup>
        </Dropdown.Content>
      </Dropdown.Portal>
    </Dropdown.Root>
  );
}
