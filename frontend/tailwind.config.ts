import type { Config } from 'tailwindcss';

const config: Config = {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        paper: '#F6F1E7',
        'paper-dark': '#EDE5D5',
        ink: '#1B1A17',
        'red-pen': '#B3261E',
        approved: '#2F6B4F',
        ochre: '#B7791F'
      },
      fontFamily: {
        serif: ['Newsreader', 'Georgia', 'Cambria', 'serif'],
        sans: ['"IBM Plex Sans"', 'system-ui', '-apple-system', 'sans-serif'],
        mono: ['"IBM Plex Mono"', 'ui-monospace', 'SFMono-Regular', 'monospace']
      },
      borderRadius: {
        xs: '2px',
        sm: '3px',
        DEFAULT: '4px'
      }
    }
  },
  plugins: []
};

export default config;
