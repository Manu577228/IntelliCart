import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

const target = process.env.INTELLICART_API_PROXY || "http://127.0.0.1:8080";
const proxy = {
  "/api": { target },
  "/openapi.json": { target }
};

export default defineConfig({
  plugins: [react()],
  server: { proxy },
  preview: { proxy }
});
