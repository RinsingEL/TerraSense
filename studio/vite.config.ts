import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

const apiPort = Number(process.env.TERRASENSE_STUDIO_API_PORT || 31317);

export default defineConfig({
  plugins: [react()],
  server: {
    host: "127.0.0.1",
    port: 31318,
    strictPort: false,
    proxy: {
      "/api": `http://127.0.0.1:${apiPort}`,
      "/files": `http://127.0.0.1:${apiPort}`
    }
  },
  build: {
    outDir: "dist",
    emptyOutDir: true
  }
});
