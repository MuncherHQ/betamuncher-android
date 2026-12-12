import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { after, test } from 'node:test';
import { fileURLToPath } from 'node:url';

const script = fileURLToPath(new URL('./check-commit-msg.sh', import.meta.url));
// Outside any repository, so the in-progress merge/revert skip never applies.
const directory = mkdtempSync(join(tmpdir(), 'check-commit-msg-'));
after(() => rmSync(directory, { recursive: true, force: true }));

// Git settings come only from the file each test writes here: inherited GIT_*
// variables (a hook's GIT_EDITOR=: among them) and user or system
// configuration would change what the script strips.
const baseEnv = Object.fromEntries(
  Object.entries(process.env).filter(([key]) => !key.startsWith('GIT_'))
);

let count = 0;
function check(message, { strict = false, env = {}, config = '' } = {}) {
  const file = join(directory, 'msg' + ++count);
  writeFileSync(file, message);
  const gitConfig = join(directory, 'config' + count);
  writeFileSync(gitConfig, config);
  const result = spawnSync(
    'sh',
    [script, ...(strict ? ['--strict'] : []), file],
    {
      cwd: directory,
      encoding: 'utf8',
      env: {
        ...baseEnv,
        GIT_CONFIG_GLOBAL: gitConfig,
        GIT_CONFIG_NOSYSTEM: '1',
        ...env,
      },
    }
  );
  return { code: result.status, stderr: result.stderr };
}

const EM = '\u2014';
const EN = '\u2013';

test('conventional headers pass', () => {
  for (const message of [
    'fix: treat ineligible play pages as full not open\n',
    'feat(sync): upload visible betas only\n\nBody text.\n',
    'build(deps)!: drop the old gradle plugin\n',
    'ci: check commit messages on pull requests',
    'docs: explain the setup\n\nCo-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>\n',
    'revert: undo the cookie change\n',
    'Revert "fix: treat ineligible play pages as full not open"\n\nThis reverts commit abc.\n',
    '\n\nfix: leading blank lines are not the header\n',
    '\uFEFFfix: a byte order mark is ignored\r\n\r\nWindows line endings.\r\n',
  ])
    assert.deepEqual(check(message), { code: 0, stderr: '' }, message);
});

test('wrong type, missing type and wip are rejected', () => {
  for (const message of [
    'wip: half done\n',
    'WIP\n',
    'Fix the parser\n',
    'feature: new thing\n',
    'fix:missing space\n',
    'fix(Sync): uppercase scope\n',
    'fix : space before colon\n',
    '',
    '# only a comment\n',
  ])
    assert.equal(check(message).code, 1, JSON.stringify(message));
  assert.match(check('wip: half done\n').stderr, /no wip type/);
});

test('header length limit is 72 characters', () => {
  const at = 'fix: ' + 'a'.repeat(67);
  assert.equal(at.length, 72);
  assert.equal(check(at + '\n').code, 0);
  const over = check(at + 'b\n');
  assert.equal(over.code, 1);
  assert.match(over.stderr, /73 characters; the limit is 72/);
});

test('header length counts UTF-8 characters, even under LC_ALL=C', () => {
  const at = 'fix: ' + '\u00e9'.repeat(67);
  assert.equal([...at].length, 72);
  for (const env of [{}, { LC_ALL: 'C', LANG: 'C' }]) {
    assert.deepEqual(check(at + '\n', { env }), { code: 0, stderr: '' });
    const over = check(at + '\u00e9\n', { env });
    assert.equal(over.code, 1);
    assert.match(over.stderr, /73 characters; the limit is 72/);
  }
});

test('the hook counts characters in i18n.commitEncoding; CI counts UTF-8', () => {
  const config = '[i18n]\n\tcommitEncoding = ISO-8859-1\n';
  // U+00B5 is the single byte B5 in ISO-8859-1, which a UTF-8 count would
  // drop as a continuation byte.
  const latin1 = text => Buffer.from(text, 'latin1');
  const at = 'fix: ' + '\u00b5'.repeat(67);
  for (const env of [{}, { LC_ALL: 'C', LANG: 'C' }]) {
    assert.deepEqual(check(latin1(at + '\n'), { config, env }), {
      code: 0,
      stderr: '',
    });
    const over = check(latin1(at + '\u00b5\n'), { config, env });
    assert.equal(over.code, 1);
    assert.match(over.stderr, /73 characters; the limit is 72/);
  }
  // UTF-8 (the default, and any spelling of it) keeps the UTF-8 count.
  const utf8 = '[i18n]\n\tcommitEncoding = utf8\n';
  assert.equal(check('fix: ' + '\u00e9'.repeat(67) + '\n', { config: utf8 }).code, 0);
  // CI checks the stored UTF-8 message, whatever the local setting.
  const strictOver = check('fix: ' + '\u00b5'.repeat(68) + '\n', {
    strict: true,
    config,
  });
  assert.equal(strictOver.code, 1);
  assert.match(strictOver.stderr, /73 characters/);
  // An encoding iconv does not know fails instead of guessing.
  const unknown = check('fix: ok\n', {
    config: '[i18n]\n\tcommitEncoding = no-such-encoding\n',
  });
  assert.equal(unknown.code, 1);
  assert.match(unknown.stderr, /cannot convert it from i18n.commitEncoding/);
});

test('subject case, trailing period and missing blank line are rejected', () => {
  assert.match(check('fix: Treat pages\n').stderr, /start lowercase/);
  assert.match(check('fix: treat pages.\n').stderr, /period/);
  assert.match(check('fix: treat pages\nbody\n').stderr, /blank line/);
});

test('em and en dashes are rejected anywhere in the message', () => {
  for (const message of [
    `fix: a ${EM} b\n`,
    `fix: a to b\n\nRange 1${EN}2.\n`,
    `fix: ok\n\nBody ${EM} here.\n`,
  ]) {
    const result = check(message);
    assert.equal(result.code, 1, message);
    assert.match(result.stderr, /em\/en dashes/);
  }
  assert.equal(check('fix: plain - hyphen and -- double\n').code, 0);
});

test('comment lines and everything below the scissors line are ignored', () => {
  assert.equal(check(`fix: ok\n# Please enter ${EM} a message\n`).code, 0);
  assert.equal(
    check(`fix: ok\n\n# Please enter ${EM} a message\n`).code,
    0
  );
  assert.equal(
    check(
      'fix: ok\n\n# ------------------------ >8 ------------------------\n' +
        `+ added line ${EM} in the verbose diff\nWIP not a header\n`
    ).code,
    0
  );
});

test('strict mode checks the stored message as is', () => {
  // `git commit -m` stores these lines verbatim; none of them is dropped.
  const header = check('# arbitrary title\n\nfix: valid\n', { strict: true });
  assert.equal(header.code, 1);
  assert.match(header.stderr, /header must be/);
  assert.match(
    check(`fix: ok\n\n# note ${EM} here\n`, { strict: true }).stderr,
    /em\/en dashes/
  );
  assert.match(
    check(
      'fix: ok\n\n# ------------------------ >8 ------------------------\n' +
        `below ${EN} the line\n`,
      { strict: true }
    ).stderr,
    /em\/en dashes/
  );
});

test('without an editor the hook keeps what git keeps', () => {
  const noEditor = { GIT_EDITOR: ':' };
  // Default cleanup without an editor is `whitespace`: `#` lines and the
  // scissors line stay in the stored message.
  assert.equal(check('# title\n\nfix: ok\n', { env: noEditor }).code, 1);
  assert.equal(
    check(`fix: ok\n\n# note ${EM}\n`, { env: noEditor }).code,
    1
  );
  assert.equal(
    check(
      'fix: ok\n\n# ------------------------ >8 ------------------------\n' +
        `below ${EN}\n`,
      { env: noEditor }
    ).code,
    1
  );
  // commit.cleanup=strip drops comment lines even without an editor.
  assert.equal(
    check(`fix: ok\n\n# note ${EM}\n`, {
      env: noEditor,
      config: '[commit]\n\tcleanup = strip\n',
    }).code,
    0
  );
  // commit.cleanup=verbatim keeps them even with an editor.
  assert.equal(
    check(`fix: ok\n\n# note ${EM}\n`, {
      config: '[commit]\n\tcleanup = verbatim\n',
    }).code,
    1
  );
});

test('with an editor the scissors cut follows the cleanup mode', () => {
  const message =
    'fix: ok\n# ------------------------ >8 ------------------------\n' +
    `bad ${EM} text\n`;
  for (const mode of ['verbatim', 'whitespace'])
    assert.equal(
      check(message, { config: `[commit]\n\tcleanup = ${mode}\n` }).code,
      1,
      mode + ' keeps the cut line and the text below'
    );
  for (const mode of ['scissors', 'strip', 'default'])
    assert.equal(
      check(message, { config: `[commit]\n\tcleanup = ${mode}\n` }).code,
      0,
      mode
    );
  assert.equal(
    check(message, {
      config: '[commit]\n\tcleanup = verbatim\n\tverbose = true\n',
    }).code,
    0,
    'commit.verbose cuts the diff in every mode'
  );
});

test('a configured comment character replaces #', () => {
  const config = '[core]\n\tcommentChar = ";"\n';
  assert.equal(check(`fix: ok\n\n; note ${EM}\n`, { config }).code, 0);
  assert.equal(check(`fix: ok\n\n# note ${EM}\n`, { config }).code, 1);
  assert.equal(
    check(
      'fix: ok\n\n; ------------------------ >8 ------------------------\n' +
        `below ${EN}\n`,
      { config }
    ).code,
    0
  );
});

test('commentChar auto reads the character Git chose', () => {
  const config = '[core]\n\tcommentChar = auto\n';
  const please = c =>
    `${c} Please enter the commit message for your changes. Lines starting\n`;
  // Git's template line names the character: its comment lines are dropped.
  assert.equal(
    check(`fix: ok\n\n${please('#')}# note ${EM}\n`, { config }).code,
    0
  );
  // The message starts a line with #, so Git chose ;. The # line is text.
  assert.equal(
    check(`fix: ok\n\n# kept ${EM}\n${please(';')}; note ${EM}\n`, {
      config,
    }).code,
    1
  );
  assert.equal(
    check(`fix: ok\n\n# kept\n${please(';')}; note ${EM}\n`, { config })
      .code,
    0
  );
  // Without an editor (git commit -F or -m) the file is the buffer Git
  // scanned: the first of #;@!$%^&|: that starts no line. Git's help line is
  // not looked for, since it would be message text there.
  const noEditor = { GIT_EDITOR: ':' };
  const strip = config + '[commit]\n\tcleanup = strip\n';
  const plain = (message, options = {}) =>
    check(message, { config: strip, env: noEditor, ...options }).code;
  assert.equal(plain(`fix: ok\n\n# note ${EM}\n`), 1);
  assert.equal(plain(`fix: ok\n\n# a\n; b\n@ note ${EM}\n`), 1);
  assert.equal(plain(`fix: ok\n\nplain ${EM}\n`), 1);
  assert.equal(plain('fix: ok\n\n# a\n; b\n'), 0);
  assert.equal(plain(`fix: ok\n\n# a\n; b\n@ c ${EM}\n! d\n`), 1);
  // The review's case: with commit.cleanup=strip Git picks ; and keeps the
  // # line, so the dash in it fails here as it does in CI.
  assert.equal(plain(`fix: ok\n\n# note ${EM}\nbody\n`), 1);
  // A help line typed into a -F message is text, not Git's template.
  assert.equal(
    plain(`fix: ok\n\n${please(';')}; bad ${EM} line\nbody\n`),
    1
  );
  // With an editor and no help line, Git scanned its own template (or
  // commit.template), not the edited text: # for the default template.
  assert.equal(
    check(`fix: ok\n\n# note ${EM}\nbody\n`, { config: strip }).code,
    0
  );
  assert.equal(check(`fix: ok\n\n# note ${EM}\n`, { config }).code, 0);
  const template = join(directory, 'template.txt');
  writeFileSync(template, '# hint\n');
  const withTemplate =
    config + `[commit]\n\ttemplate = ${template.replace(/\\/g, '/')}\n`;
  assert.equal(
    check(`fix: ok\n\n# note ${EM}\n`, { config: withTemplate }).code,
    1
  );
  assert.equal(
    check(`fix: ok\n\n; note ${EM}\n`, { config: withTemplate }).code,
    0
  );
});

test('the scissors cut and comment strip run before the encoding conversion', () => {
  // A diff below the scissors line that is not valid in the encoding must
  // not stop the check: git discards it, so the hook never converts it.
  const latin = '[i18n]\n\tcommitEncoding = US-ASCII\n';
  const message = Buffer.concat([
    Buffer.from('fix: ok\n# ------------------------ >8 ------------------------\n'),
    Buffer.from([0xff, 0xfe, 0x0a]),
  ]);
  assert.deepEqual(check(message, { config: latin }), { code: 0, stderr: '' });
  // Git writes a non-ASCII comment prefix as its literal bytes: the filter
  // compares those bytes, without converting the prefix first.
  assert.deepEqual(
    check('fix: ok\n', {
      config: latin + '[core]\n\tcommentString = \u00e9\n',
    }),
    { code: 0, stderr: '' }
  );
  assert.deepEqual(
    check(`fix: ok\n\n\u00e9 note ${EM}\n`, {
      config: '[core]\n\tcommentString = \u00e9\n',
    }),
    { code: 0, stderr: '' }
  );
  const comment = Buffer.concat([
    Buffer.from('fix: ok\n\n# '),
    Buffer.from([0xff, 0x0a]),
  ]);
  assert.deepEqual(check(comment, { config: latin }), { code: 0, stderr: '' });
  // Kept text that is not valid in the encoding still fails.
  const kept = Buffer.concat([
    Buffer.from('fix: ok\n\nbody '),
    Buffer.from([0xff, 0x0a]),
  ]);
  assert.equal(check(kept, { config: latin }).code, 1);
});

test('fixup and squash pass locally and fail in strict mode', () => {
  for (const message of ['fixup! fix: ok\n', 'squash! feat: ok\n']) {
    assert.equal(check(message).code, 0, message);
    const strict = check(message, { strict: true });
    assert.equal(strict.code, 1, message);
    assert.match(strict.stderr, /autosquash/);
  }
  assert.equal(check('fix: ok\n', { strict: true }).code, 0);
});

test('bad usage exits 2', () => {
  const result = spawnSync('sh', [script], { encoding: 'utf8' });
  assert.equal(result.status, 2);
  const missing = spawnSync('sh', [script, join(directory, 'absent')], {
    encoding: 'utf8',
  });
  assert.equal(missing.status, 2);
});
