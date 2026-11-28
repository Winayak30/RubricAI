import type { Config } from 'tailwindcss';

const config: Config = {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        paper: '#F6F1E7',
        'paper-dark': '#EDE5D5',
        'paper-sheet': '#FAF6EE',
        ink: '#1B1A17',
        'ink-muted': '#59544B',
        rule: 'rgba(27, 26, 23, 0.15)',
        'red-pen': '#B3261E',
        approved: '#2F6B4F',
        ochre: '#B7791F',
        'ochre-ink': '#8A5600',
      },
      fontFamily: {
        serif: ['Newsreader', 'Georgia', 'Cambria', 'serif'],
        sans: ['"IBM Plex Sans"', 'system-ui', '-apple-system', 'sans-serif'],
        mono: ['"IBM Plex Mono"', 'ui-monospace', 'SFMono-Regular', 'monospace'],
      },
      fontWeight: {
        normal: '400',
        semibold: '600',
      },
      borderRadius: {
        none: '0px',
        xs: '2px',
        sm: '3px',
        DEFAULT: '4px',
      },
      transitionDuration: {
        150: '150ms',
        200: '200ms',
        250: '250ms',
      },
    },
  },
  plugins: [],
};

export default config;
