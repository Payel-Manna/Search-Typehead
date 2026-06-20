import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      // Forwards API calls to the Spring Boot backend during local dev,
      // so the frontend can call relative paths like /suggest instead of
      // hardcoding http://localhost:8080 everywhere.
      '/suggest': 'http://localhost:8080',
      '/search': 'http://localhost:8080',
      '/trending': 'http://localhost:8080',
      '/cache': 'http://localhost:8080',
      '/metrics': 'http://localhost:8080',
    },
  },
})
