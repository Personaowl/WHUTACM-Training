// Preserve each platform's hue while lifting text and dimming colored surfaces at night.
export function themeInk(color) {
  return color ? `light-dark(${color}, color-mix(in srgb, ${color} 50%, #e7f0ff))` : undefined;
}

export function themeTint(color, weight = 24) {
  return color ? `light-dark(${color}, color-mix(in srgb, ${color} ${weight}%, var(--paper)))` : undefined;
}
