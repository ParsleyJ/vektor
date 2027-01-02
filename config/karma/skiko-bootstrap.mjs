import { awaitSkiko } from "/base/kotlin/skiko.mjs";
import "/base/kotlin/js-reexport-symbols.mjs";

const originalLoaded = window.__karma__.loaded;
window.__karma__.loaded = function () {
  const karma = this;
  awaitSkiko.then(function () { originalLoaded.call(karma); });
};
