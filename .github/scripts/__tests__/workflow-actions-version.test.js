const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const WORKFLOWS_DIR = path.resolve(__dirname, '../../workflows');

const DEPRECATED_ACTION_PINS = [
  'actions/checkout@v4',
  'actions/setup-java@v4',
  'actions/setup-node@v4',
  'actions/github-script@v7',
  'actions/cache@v4',
  'softprops/action-gh-release@v2'
];

const EXPECTED_ACTION_VERSIONS = new Map([
  ['actions/checkout', 'v7'],
  ['actions/setup-java', 'v6'],
  ['actions/setup-node', 'v7'],
  ['actions/github-script', 'v9'],
  ['actions/cache', 'v6'],
  ['softprops/action-gh-release', 'v3']
]);

function readWorkflowFiles() {
  const entries = fs.readdirSync(WORKFLOWS_DIR, { withFileTypes: true });
  return entries
    .filter((entry) => entry.isFile() && (entry.name.endsWith('.yml') || entry.name.endsWith('.yaml')))
    .map((entry) => ({
      name: entry.name,
      content: fs.readFileSync(path.join(WORKFLOWS_DIR, entry.name), 'utf8')
    }));
}

test('GitHub Actions Workflows — Zero deprecated Node 20 action pins', async (t) => {
  const workflows = readWorkflowFiles();
  assert.ok(workflows.length > 0, 'Expected at least one workflow file in .github/workflows');

  for (const workflow of workflows) {
    await t.test(`${workflow.name} contains no deprecated Node 20 action versions`, () => {
      for (const deprecatedPin of DEPRECATED_ACTION_PINS) {
        assert.equal(
          workflow.content.includes(deprecatedPin),
          false,
          `Deprecated action pin "${deprecatedPin}" found in ${workflow.name}`
        );
      }
    });
  }
});

test('GitHub Actions Workflows — All core actions use Node 24 compatible major versions', async (t) => {
  const workflows = readWorkflowFiles();
  const usesRegex = /uses:\s*([a-zA-Z0-9_.-]+\/[a-zA-Z0-9_.-]+)@(v\d+)/g;

  for (const workflow of workflows) {
    await t.test(`${workflow.name} pins core actions to expected Node 24 major versions`, () => {
      for (const match of workflow.content.matchAll(usesRegex)) {
        const [, actionName, version] = match;
        if (EXPECTED_ACTION_VERSIONS.has(actionName)) {
          const expectedVersion = EXPECTED_ACTION_VERSIONS.get(actionName);
          assert.equal(
            version,
            expectedVersion,
            `Expected ${actionName}@${expectedVersion} in ${workflow.name}, found ${actionName}@${version}`
          );
        }
      }
    });
  }
});

test('GitHub Actions Workflows — setup-node steps target Node 24', async (t) => {
  const workflows = readWorkflowFiles();
  const setupNodeBlockRegex = /uses:\s*actions\/setup-node@v7[\s\S]*?node-version:\s*['"]?([^'"\s]+)['"]?/g;

  for (const workflow of workflows) {
    if (!workflow.content.includes('actions/setup-node')) {
      continue;
    }

    await t.test(`${workflow.name} configures setup-node with node-version '24'`, () => {
      const matches = [...workflow.content.matchAll(setupNodeBlockRegex)];
      assert.ok(
        matches.length >= 1,
        `Expected at least one actions/setup-node@v7 step with node-version in ${workflow.name}`
      );
      for (const match of matches) {
        assert.equal(
          match[1],
          '24',
          `Expected node-version '24' in ${workflow.name}, found '${match[1]}'`
        );
      }
    });
  }
});
