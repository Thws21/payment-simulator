import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

export default defineConfig({
  plugins: [react()],
  server: {
    // Frontend gọi cùng tiền tố API ở cả môi trường dev và bản build.
    proxy: { "/api": { target: process.env.ACQ_API_TARGET || "http://127.0.0.1:8080" } },
  },
});
