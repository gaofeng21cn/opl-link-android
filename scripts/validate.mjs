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

const blueprint = JSON.parse(await readFile(path.join(root, 'contracts/android-blueprint.json'), 'utf8'));
assert.equal(blueprint.schema, 'opl_link_android_blueprint.v1');
assert.equal(blueprint.authority_role, 'local_implementation_blueprint_not_cross_repo_ssot');
assert.equal(blueprint.android_toolchain?.target_sdk >= 35, true, 'target_sdk must be >= 35');
assert.equal(blueprint.android_toolchain?.page_size_alignment_kb, 16, '16KB ELF page alignment is mandatory');
assert.equal(blueprint.evidence_boundary?.emulator_proves_physical_device, false, 'AVD must not claim physical device parity');
assert.equal(blueprint.build_flavors?.base?.proot_bundled, false, 'base store-compliant flavor must not bundle PRoot');
assert.equal(blueprint.protocol_pin?.single_codex_authority, true);
assert.equal(blueprint.protocol_pin?.dsh_agent_loop_allowed, false);
assert.equal(blueprint.local_host_runtime_admission?.manifest_schema, 'opl_studio_android_runtime.v1');
assert.equal(blueprint.local_host_runtime_admission?.co_shipped_manifest_sha256_is_release_authentication, false);
assert.ok(blueprint.local_host_runtime_admission?.production_activation_requires?.includes('independent_manifest_provenance_or_signature'));
const invokeSource = await readFile(path.join(root, 'core/link-protocol/src/main/kotlin/cn/onepersonlab/opl/link/protocol/LinkWire.kt'), 'utf8');
const entries = invokeSource.split('enum class LinkInvokeMethod')[1].split('{')[1].split(';')[0];
assert.deepEqual([...entries.matchAll(/^\s*(\w+)(?:\(true\))?[,\s]*$/gm)].map(match => match[1]), blueprint.protocol_pin.allowed_methods);
assert.equal(blueprint.protocol_pin.remote_execution_owner, 'selected_host_and_harness');
assert.equal(blueprint.workspace_storage?.raw_sdcard_codex_execution_allowed, false);

const protocolSource = path.join(root, 'core/link-protocol/src');
const protocolFiles = (await walk(protocolSource)).filter(file => /\.(kt|java)$/.test(file));
assert.ok(protocolFiles.length > 0, 'JVM protocol sources must exist');
for (const file of protocolFiles) {
  const content = await readFile(file, 'utf8');
  assert.doesNotMatch(content, /^\s*import\s+android\./m, `${file} must stay Android-free`);
}

const appBuild = await readFile(path.join(root, 'app/build.gradle.kts'), 'utf8');
const localRuntimeBinding = /^\s*"localHostImplementation"\(project\(":core:local-runtime"\)\)\s*$/m;
assert.match(appBuild, localRuntimeBinding);
assert.doesNotMatch(appBuild.replace(localRuntimeBinding, ''), /:core:local-runtime/);
assert.match(appBuild, /create\("base"\)[\s\S]*?buildConfigField\("boolean", "LOCAL_HOST_ENABLED", "false"\)/);
assert.match(appBuild, /create\("localHost"\)[\s\S]*?buildConfigField\("boolean", "LOCAL_HOST_ENABLED", "true"\)/);
assert.match(appBuild, /buildConfigField\("boolean", "LOCAL_HOST_ENABLED", "false"\)\s*if \(releaseSigningReady\)/,
  'unqualified localHost release must keep its production runtime gate disabled');
assert.match(appBuild, /variant\.name == "localHostRelease"\) variant\.enable = false/,
  'unqualified localHost release must not package its runtime at all');
for (const file of files.filter(file => file.endsWith('build.gradle.kts') && file !== path.join(root, 'app/build.gradle.kts'))) {
  assert.doesNotMatch(await readFile(file, 'utf8'), /:core:local-runtime/);
}

const noiseFixture = JSON.parse(await readFile(path.join(root, 'fixtures/protocol/noise-ik.json'), 'utf8'));
assert.equal(noiseFixture.suite, 'Noise_IK_25519_ChaChaPoly_SHA256');
assert.equal(Array.isArray(noiseFixture.vectors) && noiseFixture.vectors.length > 0, true);

console.log('Blueprint manifest, JSON schemas, local document links, and protocol fixtures are valid.');
