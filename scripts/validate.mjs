import { access, readFile, readdir, realpath } from 'node:fs/promises';
import assert from 'node:assert/strict';
import path from 'node:path';

const root = process.cwd();
const skipDirs = new Set(['node_modules', '.gradle', 'build', 'dist', 'tmp', '.idea', '.codegraph']);

async function walk(directory) {
  const files = [];
  for (const entry of await readdir(directory, { withFileTypes: true })) {
    if (entry.name === '.git' || skipDirs.has(entry.name)) continue;
    if (entry.name.startsWith('.') && entry.name !== '.github') continue;
    const file = path.join(directory, entry.name);
    if (entry.isDirectory()) {
      files.push(...await walk(file));
    } else {
      files.push(file);
    }
  }
  return files;
}

const files = await walk(root);
for (const file of files) {
  if (file.endsWith('.json')) {
    JSON.parse(await readFile(file, 'utf8'));
  }
  if (file.endsWith('.md')) {
    const content = await readFile(file, 'utf8');
    for (const match of content.matchAll(/\]\(([^\s)]+)\)/g)) {
      const target = match[1].split('#')[0];
      if (!target || /^[a-z]+:/i.test(target)) continue;
      await access(path.resolve(path.dirname(await realpath(file)), decodeURIComponent(target)));
    }
  }
}

const requiredFiles = [
  'AGENTS.md',
  'LICENSE',
  'README.md',
  'PRODUCT.md',
  'DESIGN.md',
  'THIRD_PARTY_NOTICES.md',
  'package.json',
  'contracts/android-blueprint.json',
  'docs/product.md',
  'docs/architecture.md',
  'docs/delivery-plan.md',
  'docs/phase-0-poc-plan.md',
  'docs/testing-and-avd.md',
  'fixtures/protocol/noise-ik.json',
  'fixtures/protocol/node-noise-peer.mjs',
  'assets/branding/opl-link-logo.png',
  '.github/workflows/repository-checks.yml',
  '.github/ISSUE_TEMPLATE/beta-device-report.md',
  'settings.gradle.kts',
  'build.gradle.kts',
  'gradle.properties',
  'gradle/libs.versions.toml',
  'gradle/verification-metadata.xml',
  'gradle/wrapper/gradle-wrapper.jar',
  'gradle/wrapper/gradle-wrapper.properties',
  'gradlew',
  'gradlew.bat',
];

for (const relPath of requiredFiles) {
  await access(path.join(root, relPath));
}

const protocolSource = path.join(root, 'core/link-protocol/src');
const protocolFiles = (await walk(protocolSource)).filter(file => /\.(kt|java)$/.test(file));
assert.ok(protocolFiles.length > 0, 'JVM protocol sources must exist');
for (const file of protocolFiles) {
  const content = await readFile(file, 'utf8');
  assert.doesNotMatch(content, /^\s*import\s+android\./m, `${file} must stay Android-free`);
}

const noiseFixture = JSON.parse(await readFile(path.join(root, 'fixtures/protocol/noise-ik.json'), 'utf8'));
assert.equal(noiseFixture.suite, 'Noise_IK_25519_ChaChaPoly_SHA256');
assert.equal(Array.isArray(noiseFixture.vectors) && noiseFixture.vectors.length > 0, true);

console.log('JSON, local document links, and protocol fixtures are valid.');
