import { defineConfig } from "vitest/config";

export default defineConfig({
  test: {
    // Las pruebas comparten una base de datos real: una después de otra.
    fileParallelism: false,
  },
});
