#!/usr/bin/env node
'use strict';

// Workbox 7.4.1 uses @rollup/plugin-terser's os.cpus() count directly.
// On Termux/Android ARM64, os.cpus() can be empty even when CPUs are available,
// which leaves Terser's worker pool at zero and stalls Service Worker generation.
// Keep the workaround local to Workbox's Service Worker minifier and use one
// worker only on affected runtimes; normal desktop builds remain unchanged.

const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');

if (os.cpus().length > 0) {
  process.exit(0);
}

const workboxEntry = require.resolve('workbox-build');
const workboxBuildDir = path.dirname(workboxEntry);
const packagePath = path.resolve(workboxBuildDir, '..', 'package.json');
const bundlePath = path.join(workboxBuildDir, 'lib', 'bundle.js');

if (!fs.existsSync(packagePath) || !fs.existsSync(bundlePath)) {
  throw new Error('Workbox build files were not found; refusing an unverified patch.');
}

const workboxPackage = JSON.parse(fs.readFileSync(packagePath, 'utf8'));
if (workboxPackage.version !== '7.4.1') {
  throw new Error(
    `Unsupported workbox-build version ${workboxPackage.version}; review the worker workaround before updating it.`,
  );
}

const source = fs.readFileSync(bundlePath, 'utf8');
if (/plugin_terser_1\.default\)\(\{\s*maxWorkers:\s*1\s*,/.test(source)) {
  process.exit(0);
}

const pattern = /plugin_terser_1\.default\)\(\{\s*(?=mangle\s*:)/g;
const matches = source.match(pattern) || [];
if (matches.length !== 1) {
  throw new Error(
    `Expected exactly one Workbox Terser configuration, found ${matches.length}; refusing to modify the dependency.`,
  );
}

const patched = source.replace(pattern, 'plugin_terser_1.default)({ maxWorkers: 1, ');
fs.writeFileSync(bundlePath, patched, 'utf8');

if (!/plugin_terser_1\.default\)\(\{\s*maxWorkers:\s*1\s*,/.test(fs.readFileSync(bundlePath, 'utf8'))) {
  throw new Error('Workbox Terser worker patch verification failed.');
}

process.stdout.write('Applied Termux-safe Workbox Terser worker limit (1).\n');
