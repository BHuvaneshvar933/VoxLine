/** @type {import('tailwindcss').Config} */
export default {
  darkMode: ['class'],
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        border: 'hsl(217 33% 17%)',
        background: 'hsl(222 47% 6%)',
        foreground: 'hsl(210 40% 98%)',
        card: {
          DEFAULT: 'hsl(222 47% 9%)',
          foreground: 'hsl(210 40% 98%)',
        },
        primary: {
          DEFAULT: 'hsl(217 91% 60%)',
          foreground: 'hsl(222 47% 6%)',
        },
        muted: {
          DEFAULT: 'hsl(217 33% 14%)',
          foreground: 'hsl(215 20% 65%)',
        },
        destructive: {
          DEFAULT: 'hsl(0 84% 60%)',
          foreground: 'hsl(210 40% 98%)',
        },
      },
    },
  },
  plugins: [],
};
