import { defineConfig } from "vite";
import tailwind from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";

// Embedded Linux browsers can expose "en-US@posix", rejected by Intl.
// Use the same numeric locale as the dashboard for chart axes.
const chartLocale = {
  name: "chart-locale",
  enforce: "pre",
  transform(source, id) {
    if (id.endsWith("/uplot/dist/uPlot.esm.js")) {
      return source.replace("domEnv ? nav.language : 'en-US'", "'en-US'");
    }
  },
};
export default defineConfig({
  plugins: [react(), tailwind(), chartLocale],
  build: { assetsInlineLimit: 0 },
});
