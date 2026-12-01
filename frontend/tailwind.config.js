/** @type {import('tailwindcss').Config} */
export default {
  content: [
    "./index.html",
    "./src/**/*.{js,ts,jsx,tsx}",
  ],
  theme: {
    extend: {
      colors: {
        'bg-primary': 'var(--paper)',
        'bg-secondary': 'var(--soft)',
        'text-primary': 'var(--ink)',
        'text-secondary': 'var(--muted)',
        'success': 'var(--mint-ink)',
        'success-solid': 'var(--success-fill)',
        'warning': 'var(--amber-ink)',
        'error': 'var(--danger-ink)',
        'border': 'var(--line)',
        'hover': 'var(--surface-hover)',
        'active': 'var(--surface-active)',
        'action': 'var(--action-fill)',
        'action-hover': 'var(--action-hover)',
        'tone-blue': 'var(--accent-soft)',
        'tone-mint': 'var(--teal-soft)',
        'tone-amber': 'var(--amber-soft)',
        'tone-violet': 'var(--violet-soft)',
        'tone-danger': 'var(--danger-soft)',
        'ink-blue': 'var(--blue-ink)',
        'ink-violet': 'var(--violet-ink)',
      },
      borderRadius: {
        'ui': '16px',
      },
      maxWidth: {
        'page': '1540px',
      },
      spacing: {
        'page': '32px',
      },
      fontSize: {
        'nav': '14px',
      },
    },
  },
  plugins: [],
}
