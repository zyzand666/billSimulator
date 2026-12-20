import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

export default defineConfig({
  plugins: [react()],
  build: {
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (id.includes("node_modules")) {
            return "vendor";
          }
          // 不再把全部 /src/constants/ 强行合并到一个首屏大 chunk：
          // businessFlows.js(301KB)、searchIndex.js(48KB)、chaosScenarios.js(22KB) 等
          // 将自动随各自的 React.lazy 页面按需加载，显著压低首屏下载与解析体积。
        },
      },
    },
  },
  server: {
    port: 5173,
    watch: {
      // 编辑器和补丁工具会在源码目录临时写入 .tmpdir，忽略后可避免 Windows 下 EBUSY 导致 dev server 退出
      ignored: ["**/.*.tmpdir/**", "**/*.tmp"],
    },
    proxy: {
      "/api": "http://localhost:8080",
      "/dev": "http://localhost:8080",
      "/exchange": "http://localhost:8080",
      "/mcp": "http://localhost:8080",
    },
  },
});
