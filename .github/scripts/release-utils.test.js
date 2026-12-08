const test = require('node:test');
const assert = require('node:assert/strict');
const {
  calculateBranchMetadata,
  validateBranchTarget,
  computeNextVersion,
  computeReleaseVersion,
  parseSemver,
  compareSemver,
  extractPomVersion,
  computeDevelopSyncSnapshotVersion,
  stampChangelogRelease,
  initializeUnreleasedChangelog,
  extractReleaseNotes,
  resolveAutomationToken,
  buildSyncPrMetadata
} = require('./release-utils');

test('calculateBranchMetadata — issue branching simulation', async (t) => {
  await t.test('provisions release/* branch from develop and prepares auto-PR payload for release label', () => {
    const meta = calculateBranchMetadata({
      labelName: 'release',
      issueNumber: 35,
      rawTitle: 'feat(release): VoicePulse 0.1.0 production release',
      issueBody: '## Scope\n- Release candidate 0.1.0\n\nCloses #35'
    });

    assert.equal(meta.shouldCreate, true);
    assert.equal(meta.baseBranch, 'develop');
    assert.equal(meta.branchName, 'release/VP-35-voicepulse-0-1-0-production-re');
    assert.equal(meta.isRelease, true);
    assert.equal(meta.isMajor, false);
    assert.equal(meta.prTitle, 'feat(release): VoicePulse 0.1.0 production release (#35)');
    assert.match(meta.prBody, /Closes #35/);
  });

  await t.test('detects major release breaking changes in issue body', () => {
    const meta = calculateBranchMetadata({
      labelName: 'release',
      issueNumber: 36,
      rawTitle: '[VP-36] Release 1.0.0 breaking change',
      issueBody: '- [x] Major Release (Breaking Changes)\n\nCloses #36'
    });

    assert.equal(meta.shouldCreate, true);
    assert.equal(meta.isRelease, true);
    assert.equal(meta.isMajor, true);
    assert.equal(meta.prTitle, 'Release 1.0.0 breaking change (#36)');
  });

  await t.test('provisions hotfix/* branch from main without auto-PR', () => {
    const meta = calculateBranchMetadata({
      labelName: 'hotfix',
      issueNumber: 37,
      rawTitle: 'fix(gateway): resolve netty connection leak in production',
      issueBody: 'Production memory leak fix.'
    });

    assert.equal(meta.shouldCreate, true);
    assert.equal(meta.baseBranch, 'main');
    assert.equal(meta.branchName, 'hotfix/VP-37-resolve-netty-connection-leak');
    assert.equal(meta.isRelease, false);
  });

  await t.test('provisions bugfix/* branch from develop for bug label', () => {
    const meta = calculateBranchMetadata({
      labelName: 'bug',
      issueNumber: 38,
      rawTitle: 'fix(core): null pointer in audio buffer',
      issueBody: 'Bug details'
    });

    assert.equal(meta.shouldCreate, true);
    assert.equal(meta.baseBranch, 'develop');
    assert.equal(meta.branchName, 'bugfix/VP-38-null-pointer-in-audio-buffer');
    assert.equal(meta.isRelease, false);
  });

  await t.test('returns shouldCreate=false for non-triggering labels', () => {
    const meta = calculateBranchMetadata({
      labelName: 'wontfix',
      issueNumber: 39,
      rawTitle: 'Ignored issue',
      issueBody: ''
    });

    assert.equal(meta.shouldCreate, false);
  });

  await t.test('prioritizes bug over ci-cd and tooling when labelNames contains multiple labels (Issue #87 scenario)', () => {
    const meta = calculateBranchMetadata({
      labelNames: ['ci-cd', 'tooling', 'bug'],
      issueNumber: 87,
      rawTitle: 'fix(ci): resolve webhook race condition and unhandled 422 errors in branch provisioning workflow'
    });

    assert.equal(meta.shouldCreate, true);
    assert.equal(meta.baseBranch, 'develop');
    assert.equal(meta.branchName, 'bugfix/VP-87-resolve-webhook-race-condition');
    assert.equal(meta.isRelease, false);
  });

  await t.test('prioritizes release over bug when both are present in labelNames', () => {
    const meta = calculateBranchMetadata({
      labelNames: ['bug', 'release'],
      issueNumber: 88,
      rawTitle: 'feat(release): VoicePulse 0.5.0 production release'
    });

    assert.equal(meta.shouldCreate, true);
    assert.equal(meta.baseBranch, 'develop');
    assert.equal(meta.branchName, 'release/VP-88-voicepulse-0-5-0-production-re');
    assert.equal(meta.isRelease, true);
  });

  await t.test('prioritizes hotfix over bug when both are present in labelNames', () => {
    const meta = calculateBranchMetadata({
      labelNames: ['hotfix', 'bug'],
      issueNumber: 89,
      rawTitle: 'fix(gateway): critical leak in production'
    });

    assert.equal(meta.shouldCreate, true);
    assert.equal(meta.baseBranch, 'main');
    assert.equal(meta.branchName, 'hotfix/VP-89-critical-leak-in-production');
    assert.equal(meta.isRelease, false);
  });

  await t.test('prioritizes refactor over feature labels in labelNames', () => {
    const meta = calculateBranchMetadata({
      labelNames: ['enhancement', 'refactor'],
      issueNumber: 90,
      rawTitle: 'refactor(core): decouple state transition logic'
    });

    assert.equal(meta.shouldCreate, true);
    assert.equal(meta.baseBranch, 'develop');
    assert.equal(meta.branchName, 'refactor/VP-90-decouple-state-transition-logi');
    assert.equal(meta.isRelease, false);
  });

  await t.test('prioritizes internal over feature labels in labelNames', () => {
    const meta = calculateBranchMetadata({
      labelNames: ['tooling', 'internal'],
      issueNumber: 91,
      rawTitle: 'chore(ci): update cache action to v4'
    });

    assert.equal(meta.shouldCreate, true);
    assert.equal(meta.baseBranch, 'develop');
    assert.equal(meta.branchName, 'internal/VP-91-update-cache-action-to-v4');
    assert.equal(meta.isRelease, false);
  });

  await t.test('resolves feature branch when only secondary labels are present in labelNames', () => {
    const meta = calculateBranchMetadata({
      labelNames: ['tooling', 'ci-cd'],
      issueNumber: 92,
      rawTitle: 'ci(workflows): add status monitoring script'
    });

    assert.equal(meta.shouldCreate, true);
    assert.equal(meta.baseBranch, 'develop');
    assert.equal(meta.branchName, 'feature/VP-92-add-status-monitoring-script');
    assert.equal(meta.isRelease, false);
  });

  await t.test('handles label objects with .name property and combines with labelName', () => {
    const meta = calculateBranchMetadata({
      labelName: 'ci-cd',
      labelNames: [{ name: 'tooling' }, { name: 'bug' }],
      issueNumber: 93,
      rawTitle: 'fix(ci): idempotent branch provisioning'
    });

    assert.equal(meta.shouldCreate, true);
    assert.equal(meta.baseBranch, 'develop');
    assert.equal(meta.branchName, 'bugfix/VP-93-idempotent-branch-provisioning');
    assert.equal(meta.isRelease, false);
  });
});

test('validateBranchTarget — branch target rule enforcement', async (t) => {
  await t.test('release/* branches MUST target main', () => {
    const valid = validateBranchTarget('release/VP-35-v0-1-0', 'main');
    assert.equal(valid.valid, true);
    assert.deepEqual(valid.labels, ['release']);

    const invalid = validateBranchTarget('release/VP-35-v0-1-0', 'develop');
    assert.equal(invalid.valid, false);
    assert.match(invalid.error, /MUST target 'main'/);
  });

  await t.test('hotfix/* branches MUST target main', () => {
    const valid = validateBranchTarget('hotfix/VP-33-fix', 'main');
    assert.equal(valid.valid, true);
    assert.deepEqual(valid.labels, ['hotfix']);

    const invalid = validateBranchTarget('hotfix/VP-33-fix', 'develop');
    assert.equal(invalid.valid, false);
    assert.match(invalid.error, /MUST target 'main'/);
  });

  await t.test('feature/* branches MUST target develop', () => {
    const valid = validateBranchTarget('feature/VP-32-test', 'develop');
    assert.equal(valid.valid, true);
    assert.deepEqual(valid.labels, ['enhancement']);

    const invalid = validateBranchTarget('feature/VP-32-test', 'main');
    assert.equal(invalid.valid, false);
    assert.match(invalid.error, /MUST target 'develop'/);
  });

  await t.test('bugfix/* branches MUST target develop', () => {
    const valid = validateBranchTarget('bugfix/VP-34-fix', 'develop');
    assert.equal(valid.valid, true);
    assert.deepEqual(valid.labels, ['bug']);

    const invalid = validateBranchTarget('bugfix/VP-34-fix', 'main');
    assert.equal(invalid.valid, false);
    assert.match(invalid.error, /MUST target 'develop'/);
  });

  await t.test('refactor/* and internal/* branches MUST target develop', () => {
    const refactorValid = validateBranchTarget('refactor/VP-10-cleanup', 'develop');
    assert.equal(refactorValid.valid, true);
    assert.deepEqual(refactorValid.labels, ['enhancement']);

    const internalValid = validateBranchTarget('internal/VP-12-tooling', 'develop');
    assert.equal(internalValid.valid, true);
    assert.deepEqual(internalValid.labels, ['tooling']);
  });

  await t.test('docs/* branches MUST target develop', () => {
    const valid = validateBranchTarget('docs/VP-15-rfc-update', 'develop');
    assert.equal(valid.valid, true);
    assert.deepEqual(valid.labels, ['documentation']);
  });

  await t.test('sync/main-to-develop-* MUST target develop', () => {
    const valid = validateBranchTarget('sync/main-to-develop-565d16e', 'develop');
    assert.equal(valid.valid, true);
    assert.deepEqual(valid.labels, ['sync']);

    const invalid = validateBranchTarget('sync/main-to-develop-565d16e', 'main');
    assert.equal(invalid.valid, false);
    assert.match(invalid.error, /MUST target 'develop'/);
  });

  await t.test('whitelists dependabot and copilot system branches', () => {
    const dep = validateBranchTarget('dependabot/maven/spring-boot-3.3.5', 'develop');
    assert.equal(dep.valid, true);
    assert.deepEqual(dep.labels, ['dependencies']);
  });

  await t.test('rejects disallowed legacy prefixes (feat/, fix/) and ill-formed branches', () => {
    const feat = validateBranchTarget('feat/my-branch', 'develop');
    assert.equal(feat.valid, false);
    assert.match(feat.error, /disallowed/i);

    const fix = validateBranchTarget('fix/my-bug', 'develop');
    assert.equal(fix.valid, false);
    assert.match(fix.error, /disallowed/i);

    const flat = validateBranchTarget('random-branch', 'develop');
    assert.equal(flat.valid, false);
    assert.match(flat.error, /conventions/i);
  });
});

test('computeNextVersion — semantic version bump calculations', async (t) => {
  await t.test('bumps minor version by default for planned release cycles', () => {
    const res = computeNextVersion('0.1.0');
    assert.equal(res.releaseVersion, '0.2.0');
    assert.equal(res.snapshotVersion, '0.2.0-SNAPSHOT');

    const resFromSnap = computeNextVersion('0.1.0-SNAPSHOT');
    assert.equal(resFromSnap.releaseVersion, '0.2.0');
    assert.equal(resFromSnap.snapshotVersion, '0.2.0-SNAPSHOT');
  });

  await t.test('bumps patch version when isHotfix or isPatch is set', () => {
    const res = computeNextVersion('0.1.0', { isHotfix: true });
    assert.equal(res.releaseVersion, '0.1.1');
    assert.equal(res.snapshotVersion, '0.1.1-SNAPSHOT');

    const resPatch = computeNextVersion('1.2.3', { isPatch: true });
    assert.equal(resPatch.releaseVersion, '1.2.4');
    assert.equal(resPatch.snapshotVersion, '1.2.4-SNAPSHOT');
  });

  await t.test('bumps major version when isMajor is set', () => {
    const res = computeNextVersion('0.1.0', { isMajor: true });
    assert.equal(res.releaseVersion, '1.0.0');
    assert.equal(res.snapshotVersion, '1.0.0-SNAPSHOT');

    const res2 = computeNextVersion('1.4.2', { isMajor: true });
    assert.equal(res2.releaseVersion, '2.0.0');
    assert.equal(res2.snapshotVersion, '2.0.0-SNAPSHOT');
  });

  await t.test('throws on malformed versions', () => {
    assert.throws(() => computeNextVersion('invalid'), /Invalid semver version/);
  });
});

test('stampChangelogRelease — stamps release header in CHANGELOG.md', async (t) => {
  await t.test('replaces ## [Unreleased] with version and date', () => {
    const input = '# Changelog\n\n## [Unreleased]\n\n### Added\n- Feature X';
    const res = stampChangelogRelease(input, '0.1.0', '2026-11-08');
    assert.equal(res.modified, true);
    assert.match(res.content, /## \[0\.1\.0\] - 2026-11-08/);
    assert.equal(res.content.includes('## [Unreleased]'), false);
    assert.ok(res.content.includes('- Feature X'));
  });

  await t.test('returns modified false if ## [Unreleased] is missing', () => {
    const input = '# Changelog\n\n## [0.1.0] - 2026-11-08';
    const res = stampChangelogRelease(input, '0.2.0', '2026-11-09');
    assert.equal(res.modified, false);
    assert.equal(res.content, input);
  });

  await t.test('stamps fallback entry when unreleased section has no items before previous release', () => {
    const input = '# Changelog\n\n## [Unreleased]\n\n## [0.1.0] - 2026-11-08\n\n### Added\n- Feature X\n';
    const res = stampChangelogRelease(input, '0.2.0', '2026-11-09');
    assert.equal(res.modified, true);
    assert.ok(res.content.includes('## [0.2.0] - 2026-11-09'));
    assert.ok(res.content.includes('- Maintenance release with no user-facing changes.'));
    assert.ok(res.content.includes('## [0.1.0] - 2026-11-08'));
    assert.ok(res.content.includes('- Feature X'));
  });

  await t.test('stamps fallback entry when unreleased section contains headers but no bullets', () => {
    const input = '# Changelog\n\n## [Unreleased]\n\n### Added\n\n## [0.1.0] - 2026-11-08\n';
    const res = stampChangelogRelease(input, '0.2.0', '2026-11-09');
    assert.equal(res.modified, true);
    assert.ok(res.content.includes('## [0.2.0] - 2026-11-09'));
    assert.ok(res.content.includes('- Maintenance release with no user-facing changes.'));
    assert.ok(res.content.includes('## [0.1.0] - 2026-11-08'));
  });

  await t.test('stamps fallback entry when unreleased section is at EOF with no items', () => {
    const input = '# Changelog\n\n## [Unreleased]\n';
    const res = stampChangelogRelease(input, '0.1.0', '2026-11-08');
    assert.equal(res.modified, true);
    assert.ok(res.content.includes('## [0.1.0] - 2026-11-08'));
    assert.ok(res.content.includes('- Maintenance release with no user-facing changes.'));
  });

  await t.test('preserves existing items intact when items are present with subsequent releases', () => {
    const input = '# Changelog\n\n## [Unreleased]\n\n### Added\n- New feature ([#10](url))\n\n## [0.1.0] - 2026-11-08\n\n### Fixed\n- Bugfix 1\n';
    const res = stampChangelogRelease(input, '0.2.0', '2026-11-09');
    assert.equal(res.modified, true);
    assert.ok(res.content.includes('## [0.2.0] - 2026-11-09'));
    assert.ok(res.content.includes('### Added\n- New feature ([#10](url))'));
    assert.ok(!res.content.includes('Maintenance release with no user-facing changes.'));
    assert.ok(res.content.includes('## [0.1.0] - 2026-11-08'));
  });
});

test('initializeUnreleasedChangelog — initializes clean [Unreleased] section', async (t) => {
  await t.test('inserts ## [Unreleased] on top of previous release', () => {
    const input = '# Changelog\n\nHeader\n\n## [0.1.0] - 2026-11-08\n\n### Added\n- Feature X';
    const res = initializeUnreleasedChangelog(input);
    assert.equal(res.modified, true);
    assert.match(res.content, /## \[Unreleased\]\n\n## \[0\.1\.0\] - 2026-11-08/);
  });

  await t.test('is idempotent when ## [Unreleased] is already present', () => {
    const input = '# Changelog\n\n## [Unreleased]\n\n## [0.1.0] - 2026-11-08';
    const res = initializeUnreleasedChangelog(input);
    assert.equal(res.modified, false);
    assert.equal(res.content, input);
  });
});

test('extractReleaseNotes — extracts notes for a specific version', async (t) => {
  await t.test('extracts section markdown for designated release version', () => {
    const changelog = `# Changelog

## [0.2.0] - 2026-12-01

### Added
- Item in 0.2.0

## [0.1.0] - 2026-11-08

### Added
- Item 1 in 0.1.0
- Item 2 in 0.1.0

### Fixed
- Bugfix in 0.1.0

## [0.0.1] - 2026-10-01
`;

    const notes = extractReleaseNotes(changelog, '0.1.0');
    assert.equal(notes.includes('### Added'), true);
    assert.equal(notes.includes('Item 1 in 0.1.0'), true);
    assert.equal(notes.includes('Bugfix in 0.1.0'), true);
    assert.equal(notes.includes('Item in 0.2.0'), false);
    assert.equal(notes.includes('0.0.1'), false);
  });

  await t.test('returns empty string if version not found', () => {
    const changelog = '# Changelog\n\n## [0.1.0] - 2026-11-08\n\n- item';
    const notes = extractReleaseNotes(changelog, '9.9.9');
    assert.equal(notes, '');
  });
});

test('resolveAutomationToken & buildSyncPrMetadata — release & sync PR automation helpers', async (t) => {
  await t.test('resolves PAT_TOKEN first, then AUTOMATION_TOKEN, then GITHUB_TOKEN', () => {
    assert.equal(
      resolveAutomationToken({
        patToken: 'ghp_pat',
        automationToken: 'ghp_auto',
        githubToken: 'ghs_gh'
      }),
      'ghp_pat'
    );
    assert.equal(
      resolveAutomationToken({
        patToken: '',
        automationToken: 'ghp_auto',
        githubToken: 'ghs_gh'
      }),
      'ghp_auto'
    );
    assert.equal(
      resolveAutomationToken({
        patToken: '',
        automationToken: '',
        githubToken: 'ghs_gh'
      }),
      'ghs_gh'
    );
  });

  await t.test('builds sync PR metadata omitting [skip ci]', () => {
    const syncMeta = buildSyncPrMetadata({
      currentVersion: '0.5.0',
      snapshotVersion: '0.6.0-SNAPSHOT',
      shortSha: 'ddc7749'
    });
    assert.equal(syncMeta.syncBranch, 'sync/main-to-develop-ddc7749');
    assert.equal(
      syncMeta.commitMessage,
      'chore(sync): bump version to 0.6.0-SNAPSHOT and initialize unreleased changelog'
    );
    assert.equal(syncMeta.commitMessage.includes('[skip ci]'), false);
    assert.deepEqual(syncMeta.labels, ['sync']);
  });
});

test('parseSemver & compareSemver — strict semver parsing and ordering', async (t) => {
  await t.test('parses release and -SNAPSHOT versions into numeric components', () => {
    assert.deepEqual(parseSemver('0.10.1'), { major: 0, minor: 10, patch: 1, clean: '0.10.1' });
    assert.deepEqual(parseSemver('1.2.3-SNAPSHOT'), { major: 1, minor: 2, patch: 3, clean: '1.2.3' });
  });

  await t.test('throws on malformed or non-numeric semver strings', () => {
    assert.throws(() => parseSemver(''), /Invalid semver version/);
    assert.throws(() => parseSemver('1.2'), /Invalid semver version/);
    assert.throws(() => parseSemver('1.2.x'), /Invalid semver version/);
    assert.throws(() => parseSemver('v1.2.3'), /Invalid semver version/);
  });

  await t.test('compares semver versions ignoring -SNAPSHOT suffix', () => {
    assert.equal(compareSemver('0.10.1', '0.11.0-SNAPSHOT'), -1);
    assert.equal(compareSemver('0.11.0-SNAPSHOT', '0.11.0'), 0);
    assert.equal(compareSemver('0.12.0-SNAPSHOT', '0.11.0-SNAPSHOT'), 1);
    assert.equal(compareSemver('1.0.0', '0.99.99'), 1);
  });
});

test('extractPomVersion — root project version extraction from pom.xml', async (t) => {
  await t.test('extracts root project version while ignoring parent, dependencies, and build versions', () => {
    const pom = `<?xml version="1.0" encoding="UTF-8"?>
<project>
  <!-- <version>9.9.9</version> -->
  <parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>3.3.5</version>
  </parent>
  <groupId>com.voicepulse</groupId>
  <artifactId>voice-pulse</artifactId>
  <version>0.11.0-SNAPSHOT</version>
  <properties>
    <java.version>21</java.version>
  </properties>
  <dependencies>
    <dependency>
      <groupId>org.example</groupId>
      <artifactId>lib</artifactId>
      <version>1.2.3</version>
    </dependency>
  </dependencies>
  <build>
    <plugins>
      <plugin>
        <version>4.5.6</version>
      </plugin>
    </plugins>
  </build>
</project>`;

    assert.equal(extractPomVersion(pom), '0.11.0-SNAPSHOT');
  });

  await t.test('throws when root <version> is missing', () => {
    assert.throws(() => extractPomVersion('<project><parent><version>3.3.5</version></parent></project>'), /Unable to extract root <version>/);
  });
});

test('computeDevelopSyncSnapshotVersion — monotonic non-downgrading develop sync versioning', async (t) => {
  await t.test('post-release minor sync bumps main to next minor snapshot', () => {
    const res = computeDevelopSyncSnapshotVersion('0.10.0', '0.10.0-SNAPSHOT');
    assert.deepEqual(res, {
      releaseVersion: '0.11.0',
      snapshotVersion: '0.11.0-SNAPSHOT'
    });
  });

  await t.test('post-hotfix sync preserves develop when develop is already at next minor snapshot', () => {
    const res = computeDevelopSyncSnapshotVersion('0.10.1', '0.11.0-SNAPSHOT');
    assert.deepEqual(res, {
      releaseVersion: '0.11.0',
      snapshotVersion: '0.11.0-SNAPSHOT'
    });
  });

  await t.test('post-hotfix sync never downgrades when develop is ahead of main next minor', () => {
    const res = computeDevelopSyncSnapshotVersion('0.10.1', '0.12.0-SNAPSHOT');
    assert.deepEqual(res, {
      releaseVersion: '0.12.0',
      snapshotVersion: '0.12.0-SNAPSHOT'
    });
  });

  await t.test('post-hotfix sync advances develop when develop is behind main next minor', () => {
    const res = computeDevelopSyncSnapshotVersion('0.10.1', '0.10.0-SNAPSHOT');
    assert.deepEqual(res, {
      releaseVersion: '0.11.0',
      snapshotVersion: '0.11.0-SNAPSHOT'
    });
  });

  await t.test('post-major release sync advances to next minor snapshot (1.0.0 -> 1.1.0-SNAPSHOT), never double-bumping major', () => {
    const resAfterPreBumpedMajor = computeDevelopSyncSnapshotVersion('1.0.0', '1.0.0-SNAPSHOT');
    assert.deepEqual(resAfterPreBumpedMajor, {
      releaseVersion: '1.1.0',
      snapshotVersion: '1.1.0-SNAPSHOT'
    });

    const resAfterDirectMajor = computeDevelopSyncSnapshotVersion('1.0.0', '0.11.0-SNAPSHOT');
    assert.deepEqual(resAfterDirectMajor, {
      releaseVersion: '1.1.0',
      snapshotVersion: '1.1.0-SNAPSHOT'
    });

    // Passing legacy/unexpected isMajor option must be ignored on automatic sync
    const resIgnoringIsMajor = computeDevelopSyncSnapshotVersion('1.0.0', '1.0.0-SNAPSHOT', { isMajor: true });
    assert.deepEqual(resIgnoringIsMajor, {
      releaseVersion: '1.1.0',
      snapshotVersion: '1.1.0-SNAPSHOT'
    });
  });

  await t.test('supports explicit workflow_dispatch bumpType overrides and rejects invalid bumpType', () => {
    assert.deepEqual(
      computeDevelopSyncSnapshotVersion('0.10.0', '', { bumpType: 'minor' }),
      { releaseVersion: '0.11.0', snapshotVersion: '0.11.0-SNAPSHOT' }
    );
    assert.deepEqual(
      computeDevelopSyncSnapshotVersion('0.10.0', '0.10.0-SNAPSHOT', { bumpType: 'patch' }),
      { releaseVersion: '0.10.1', snapshotVersion: '0.10.1-SNAPSHOT' }
    );
    assert.deepEqual(
      computeDevelopSyncSnapshotVersion('0.10.0', '0.10.0-SNAPSHOT', { bumpType: 'major' }),
      { releaseVersion: '1.0.0', snapshotVersion: '1.0.0-SNAPSHOT' }
    );
    assert.deepEqual(
      computeDevelopSyncSnapshotVersion('0.10.0', '1.1.0-SNAPSHOT', { bumpType: 'major' }),
      { releaseVersion: '1.1.0', snapshotVersion: '1.1.0-SNAPSHOT' }
    );
    assert.throws(
      () => computeDevelopSyncSnapshotVersion('0.10.0', '0.10.0-SNAPSHOT', { bumpType: 'invalid' }),
      /Invalid bumpType/
    );
  });
});

test('computeReleaseVersion — release branch version calculation', async (t) => {
  await t.test('strips -SNAPSHOT for standard (non-major) releases', () => {
    assert.deepEqual(
      computeReleaseVersion('0.11.0-SNAPSHOT', { isMajor: false, mainVersion: '0.10.0' }),
      { releaseVersion: '0.11.0' }
    );
    assert.deepEqual(
      computeReleaseVersion('1.1.0-SNAPSHOT', { isMajor: false, mainVersion: '1.0.0' }),
      { releaseVersion: '1.1.0' }
    );
    assert.deepEqual(
      computeReleaseVersion('1.0.0-SNAPSHOT', { isMajor: false, mainVersion: '0.10.0' }),
      { releaseVersion: '1.0.0' }
    );
  });

  await t.test('bumps to (major+1).0.0 when Major Release is checked on a minor snapshot', () => {
    assert.deepEqual(
      computeReleaseVersion('0.11.0-SNAPSHOT', { isMajor: true, mainVersion: '0.10.0' }),
      { releaseVersion: '1.0.0' }
    );
    assert.deepEqual(
      computeReleaseVersion('1.3.0-SNAPSHOT', { isMajor: true, mainVersion: '1.2.0' }),
      { releaseVersion: '2.0.0' }
    );
    assert.deepEqual(
      computeReleaseVersion('0.0.0-SNAPSHOT', { isMajor: true, mainVersion: '' }),
      { releaseVersion: '1.0.0' }
    );
  });

  await t.test('does not double-bump when develop is already pre-bumped to an unreleased X.0.0-SNAPSHOT', () => {
    assert.deepEqual(
      computeReleaseVersion('1.0.0-SNAPSHOT', { isMajor: true, mainVersion: '0.10.0' }),
      { releaseVersion: '1.0.0' }
    );
    assert.deepEqual(
      computeReleaseVersion('1.0.0-SNAPSHOT', { isMajor: true, mainVersion: '' }),
      { releaseVersion: '1.0.0' }
    );
    assert.deepEqual(
      computeReleaseVersion('2.0.0-SNAPSHOT', { isMajor: true, mainVersion: '1.4.0' }),
      { releaseVersion: '2.0.0' }
    );
  });

  await t.test('bumps major when main already released the same X.0.0 major version', () => {
    assert.deepEqual(
      computeReleaseVersion('1.0.0-SNAPSHOT', { isMajor: true, mainVersion: '1.0.0' }),
      { releaseVersion: '2.0.0' }
    );
  });
});
