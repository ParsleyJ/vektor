// Compose Multiplatform's Kotlin/JS Skiko runtime: the bindings call
// window['org_jetbrains_...'] globals installed by js-reexport-symbols.mjs,
// and the wasm module must finish loading before ui-test creates a Skia surface.
// Only the JS browser target needs this; wasmJs already awaits its runtime in the
// generated load.mjs (customContextFile).
;(function (config) {
  if (config.customContextFile) {
    return;
  }
  const fs = require("fs");
  const path = require("path");
  const kotlinDir = path.join(config.basePath, "kotlin");
  const skikoModule = path.join(kotlinDir, "skiko.mjs");
  const skikoWasm = path.join(kotlinDir, "skiko.wasm");
  const reexportSymbols = path.join(kotlinDir, "js-reexport-symbols.mjs");
  if (!fs.existsSync(skikoModule) || !fs.existsSync(skikoWasm) || !fs.existsSync(reexportSymbols)) {
    return;
  }
  const bootstrap = path.resolve(config.basePath, "../../../../config/karma/skiko-bootstrap.mjs");
  if (!fs.existsSync(bootstrap)) {
    throw new Error("Skiko Karma bootstrap not found at " + bootstrap);
  }
  config.files.push({ pattern: skikoModule, included: false, served: true, watched: false, type: "module" });
  config.files.push({ pattern: skikoWasm, included: false, served: true, watched: false });
  config.files.push({ pattern: reexportSymbols, included: false, served: true, watched: false, type: "module" });
  config.files.push({ pattern: bootstrap, included: true, served: true, watched: false, type: "module" });
})(config);
