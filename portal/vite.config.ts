/// <reference types="vitest/config" />
import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

// The app runs on 127.0.0.1:8080 (docker compose); the dev server proxies to it. Sign-in from the dev server needs
// its callback registered: AGENTGATE_PORTAL_REDIRECT_URIS=http://127.0.0.1:8080/callback,http://127.0.0.1:5173/callback
const api = process.env.AGENTGATE_API ?? "http://127.0.0.1:8080";

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    host: "127.0.0.1",
    proxy: {
      "/api": api,
      "/.well-known": api,
      "/mcp-manifest": api,
    },
  },
  build: {
    outDir: "dist",
    emptyOutDir: true,
    sourcemap: false,
  },
  test: {
    environment: "jsdom",
    setupFiles: ["./src/test/setup.ts"],
    include: ["src/**/*.test.{ts,tsx}"],
    css: false,
    restoreMocks: true,
  },
});
