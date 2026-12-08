// Release-tooling smoke check: prove that semantic-release and every plugin
// named in .releaserc.cjs can actually be loaded against the installed
// node_modules. The v26 incident — a plugin importing a semantic-release
// internal file that the major bump had removed — only surfaced inside the
// Release workflow, after the bump had already merged. Loading each package
// here catches that class of breakage on the pull request, with no secrets:
// this script never runs semantic-release itself, it only imports.
//
// Run from the repository root after `npm ci`.

import { createRequire } from "node:module";

const require = createRequire(import.meta.url);
const config = require("../../.releaserc.cjs");

const packages = new Set(["semantic-release"]);
for (const entry of config.plugins ?? []) {
  const name = Array.isArray(entry) ? entry[0] : entry;
  if (typeof name === "string" && name.length > 0) packages.add(name);
}

let failed = false;
for (const name of packages) {
  try {
    await import(name);
    console.log(`ok: ${name}`);
  } catch (error) {
    failed = true;
    console.error(`FAIL: ${name}: ${error.message}`);
  }
}

if (failed) {
  console.error(
    "Release tooling is broken: at least one plugin does not load against " +
      "the installed semantic-release. Do not merge this dependency update.",
  );
  process.exit(1);
}
console.log(`All ${packages.size} release-tooling packages load.`);
