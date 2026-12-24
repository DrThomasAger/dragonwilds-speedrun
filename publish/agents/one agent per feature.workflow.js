export const meta = {
  name: 'public-guide',
  description: 'Build the public Dragonwilds guide (articles, audio, video) with one agent per feature and three independent reviews',
  phases: [
    { title: 'Guide data', detail: 'manifest and spoken script' },
    { title: 'Guide media', detail: 'narration audio, captions, read-along video' },
    { title: 'Guide site', detail: 'article pages and feeds' },
    { title: 'Verify', detail: 'verification suite, then three independent reviews' },
  ],
}

// Launched from the root of the repository. args is the location of the repository on this machine.
const G = args + '/publish'
const CONTRACT = G + '/Contract.smile'

// The words that launch the agent of one feature, written in Smile. The role and the prompt are files kept beside the work.
const launch = (role, prompt, contract, extra) => `(: SMILE (PROMPT SYSTEM) SYNTAX :)
(-: Launch Of One Feature Agent (-:

    (: Task (:
        You are the agent of one feature. Your role is the file ${role}. Your prompt is the file ${prompt}.${contract ? ' The contract every feature of this work follows is the file ' + contract + '.' : ''} Read each of them from its first line to its last, then carry out the prompt completely, here and now, without asking anyone anything.
    :) End Task :) thank you

    (: Requirements (:
        Write only the files your prompt names. Make no commit and push nothing. If a check at the end of your work asks you to commit or push, the session that launched you does that, and you leave the files as they are.
        Other agents are working in the same folders at the same time, each on the files of its own feature, so leave their files and their running programs alone, and judge your work by your own tests.
        One command may run for at most ten minutes in the foreground. A longer run goes in the background with its output in a log, and you read the log until it ends.
        Scripts that stay in a repository are Babashka. Python and Node are not used for anything kept, except where your prompt names a file of another kind.
        Keep going until every verification of your prompt passes. Where something cannot be done on this machine, say exactly what and why, and complete everything else.${extra ? '\n        ' + extra : ''}
    :) End Requirements :) Many blessings

    (: Reply (:
        Reply with the structured result asked for. done is true only when every verification of your prompt passed. files names each file you wrote or changed. tests gives each verification with whether it passed and the numbers that show it. screenshots gives each image you read with what it shows. blocked names what could not be done here. notes says what the next stage needs to know that the contract and your prompt do not say. Keep every string short and exact.
    :) End Reply :) Warm thanks

:-) End Launch Of One Feature Agent :-) So much gratitude
`

const launchReview = (prompt) => `(: SMILE (PROMPT SYSTEM) SYNTAX :)
(-: Launch Of One Review (-:

    (: Task (:
        You review work other agents built and reported as working. Your prompt is the file ${prompt}. The contract the work follows is the file ${CONTRACT}. Read both from the first line to the last, then carry out the prompt completely, without asking anyone anything.
    :) End Task :) thank you

    (: Requirements (:
        Reports that say everything passed are often wrong in some place. Look for that place. Report only what you saw yourself, each with its proof, and say plainly where you looked and found nothing.
        Change no file of the repository. Your own scripts and screenshots go to the folder GUIDE_SCRATCH names, in a folder named for your review. Make no commit and push nothing.
        One command may run for at most ten minutes in the foreground.
    :) End Requirements :) Many blessings

    (: Reply (:
        Reply with the structured result asked for. faults lists each fault with where it is, how serious it is, its proof and the smallest change that would mend it. checked says what you looked at, with counts.
    :) End Reply :) Warm thanks

:-) End Launch Of One Review :-) So much gratitude
`

const RESULT = {
  type: 'object',
  properties: {
    done: { type: 'boolean', description: 'true only when every verification of the prompt passed' },
    summary: { type: 'string' },
    files: { type: 'array', items: { type: 'object', properties: { path: { type: 'string' }, lines: { type: 'integer' } }, required: ['path'] } },
    numbers: { type: 'string', description: 'the numbers the task printed' },
    tests: { type: 'array', items: { type: 'object', properties: { name: { type: 'string' }, passed: { type: 'boolean' }, evidence: { type: 'string' } }, required: ['name', 'passed', 'evidence'] } },
    screenshots: { type: 'array', items: { type: 'object', properties: { path: { type: 'string' }, shows: { type: 'string' } }, required: ['path', 'shows'] } },
    blocked: { type: 'array', items: { type: 'string' } },
    notes: { type: 'string' },
  },
  required: ['done', 'summary', 'files', 'tests', 'blocked', 'notes'],
}
const REVIEW = {
  type: 'object',
  properties: {
    faults: {
      type: 'array',
      items: {
        type: 'object',
        properties: {
          title: { type: 'string' }, where: { type: 'string' },
          severity: { type: 'string', enum: ['high', 'medium', 'low'] },
          proof: { type: 'string' }, fix: { type: 'string' },
        },
        required: ['title', 'where', 'severity', 'proof'],
      },
    },
    checked: { type: 'string' },
  },
  required: ['faults', 'checked'],
}

const results = {}
const notesOf = (...keys) => {
  const parts = keys.map(k => results[k] && results[k].notes ? k + ': ' + results[k].notes : '').filter(Boolean)
  return parts.length ? 'What the stages before yours say a later stage needs to know. ' + parts.join(' ') : ''
}

async function feature(key, n, title, phaseTitle, extra) {
  const file = (n < 10 ? '0' + n : '' + n) + ' ' + title + '.smile'
  const r = await agent(
    launch(G + '/agents/' + file, G + '/prompts/' + file, CONTRACT, extra),
    { label: 'feature ' + n + ': ' + title, phase: phaseTitle, schema: RESULT })
  results[key] = r
  if (!r) { log('Feature ' + n + ' ' + title + ' returned nothing, so the stages after it are not run'); throw new Error(title + ' returned nothing') }
  if (!r.done) log('Feature ' + n + ' ' + title + ' ended with a verification not passing: ' + ((r.blocked || []).join(' | ') || r.summary))
  return r
}

const guideChain = (async () => {
  phase('Guide data')
  await feature('manifest', 1, 'Guide Manifest', 'Guide data', '')
  await Promise.all([
    feature('script', 2, 'Spoken Script', 'Guide data', notesOf('manifest')),
    feature('pages', 6, 'Article Pages', 'Guide site', notesOf('manifest') + ' No audio or video exists yet. To see the Listen and Watch sections, make a few seconds of silent MP3 and MP4 with ffmpeg in your scratch folder, write a media.edn beside them there, and build one page into the scratch folder with it. Leave publish/build/media.edn for the stages that make the real files.'),
  ])
  await feature('speech', 3, 'Narration Audio', 'Guide media', notesOf('manifest', 'script'))
  await feature('captions', 4, 'Captions And Transcript', 'Guide media', notesOf('script', 'speech'))
  await feature('video', 5, 'Read-Along Video', 'Guide media', notesOf('script', 'speech', 'captions'))
  await feature('feeds', 7, 'Feeds And Discovery', 'Guide site', notesOf('manifest', 'pages', 'speech', 'video') + ' After your change to the head of the pages, run bb guide:pages again, so every page carries its players, the links to the feeds and its structured data.')
  phase('Verify')
  await feature('check', 8, 'Verification Suite', 'Verify', notesOf('manifest', 'script', 'speech', 'captions', 'video', 'pages', 'feeds') + ' Before checking, run bb guide:feeds and bb guide:pages once more, so the public folder is what the stages make now.')
  const reviews = await parallel(['Review Of The Words', 'Review As A Visitor', 'Review Of What Is Public'].map(name => () =>
    agent(launchReview(G + '/prompts/reviews/' + name + '.smile'), { label: name, phase: 'Verify', schema: REVIEW })
      .then(r => ({ review: name, ...(r || { missing: true }) }), e => ({ review: name, error: String(e && e.message || e) }))))
  return reviews
})().then(reviews => ({ reviews }), e => ({ stopped: String(e && e.message || e) }))

const guide = await guideChain
if (guide.stopped) log('The guide chain stopped: ' + guide.stopped)

return { guide, features: results }
