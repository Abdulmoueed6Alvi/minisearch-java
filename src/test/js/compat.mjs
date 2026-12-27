// Makes random scenarios, runs each in MiniSearch (JavaScript) and prints one
// JSON line per scenario: {"seed", "scenario", "expected"}. The Java tests run
// the same scenario and compare their output with "expected" byte for byte.
//
//   node compat.mjs <first seed> <count>
//
// Functions can't travel as JSON, so scenarios name them, and both sides
// implement the same named functions (see FUNCTIONS below and CompatTest.java).
import MiniSearch from 'minisearch'

const [first = '0', count = '100'] = process.argv.slice(2)

function rng (seed) {
  let a = (seed * 2654435761 + 0x9e3779b9) >>> 0
  return () => {
    a = (a + 0x6D2B79F5) >>> 0
    let t = a
    t = Math.imul(t ^ (t >>> 15), t | 1)
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61)
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

const WORDS = ('search engine index query fuzzy prefix term document field score rank boost java kotlin ' +
  'javascript rust browser server static site docs guide tutorial api summer summit sum sun sunny zen ' +
  'zenith art artist archery motorcycle maintenance moto motor café naïve résumé über straße ΣΟΦΙΑ ' +
  'ΟΔΟΣ σοφός 東京 اردو don\'t e-mail co-op 2024 20 2 v1.2 C++ #tag 0 a b I İstanbul ǅemal 𝒳ray ' +
  'can cat cats car cart card care core code coder coding cod Kafka kafkaesque').split(' ')
const PUNCT = [' ', ' ', ' ', ', ', '. ', ' - ', '! ', '\n', ' (', ') ', '… ', ' / ', '\u00a0', '\u3000', '¿', ' «', '» ']

function make (r) {
  const int = (n) => Math.floor(r() * n)
  const pick = (arr) => arr[int(arr.length)]
  const chance = (p) => r() < p

  // Some scenarios use many made-up words, for a big, deep tree of terms.
  // MiniSearch vacuums those in timed batches, so they never vacuum by themselves.
  const big = chance(0.1)
  const vocabulary = big ? [...WORDS] : WORDS
  if (big) {
    const letters = 'abcdeéfghijklmnoprstuvwyzßσ'
    for (let i = 0; i < 1500; i++) {
      let w = ''
      for (let n = 2 + int(8); n > 0; n--) w += letters[int(letters.length)]
      vocabulary.push(w)
    }
  }

  function words (min, max) {
    let s = ''
    const n = min + int(max - min + 1)
    for (let i = 0; i < n; i++) {
      let w = pick(vocabulary)
      if (chance(0.15)) w = w.toUpperCase()
      if (chance(0.1)) w = w[0].toUpperCase() + w.slice(1)
      s += (i ? pick(PUNCT) : '') + w
    }
    return s
  }

  function typo (w) {
    if (w.length < 3 || !chance(0.5)) return w
    const i = 1 + int(w.length - 2)
    switch (int(3)) {
      case 0: return w.slice(0, i) + w.slice(i + 1)
      case 1: return w.slice(0, i) + 'x' + w.slice(i)
      default: return w.slice(0, i) + w[i + 1] + w[i] + w.slice(i + 2)
    }
  }

  function queryText () {
    const n = 1 + int(3)
    const parts = []
    for (let i = 0; i < n; i++) {
      let w = pick(vocabulary)
      if (chance(0.3)) w = w.slice(0, 1 + int(w.length))
      w = typo(w)
      if (chance(0.2)) w = w.toUpperCase()
      parts.push(w)
    }
    if (chance(0.05)) return ''
    if (chance(0.05)) return '...'
    return parts.join(pick([' ', ' ', ', ', '-']))
  }

  const allFields = ['title', 'text', 'tags', 'n', '2']
  const fields = allFields.filter(() => chance(0.6))
  if (fields.length === 0) fields.push('text')
  if (chance(0.2)) fields.reverse()
  const storeFields = ['title', 'rank', 'kind', 'n', '2', 'id'].filter(() => chance(0.4))
  const options = { fields, storeFields }
  if (chance(0.2)) options.processTerm = pick(['stem', 'multi', 'dropShort'])
  if (chance(0.1)) options.tokenize = 'space'
  options.autoVacuum = big ? false : pick([false, false, true, { minDirtCount: 1 + int(5), minDirtFactor: pick([0.01, 0.1, 0.3]) }])

  function searchOpts (depth = 0) {
    const o = {}
    if (chance(0.3)) o.prefix = pick([true, false, 'last'])
    if (chance(0.3)) o.fuzzy = pick([true, false, 0.2, 0.34, 0.5, 1, 2, 'long'])
    if (chance(0.1)) o.maxFuzzy = 1 + int(3)
    if (chance(0.25)) o.combineWith = pick(['or', 'AND', 'and', 'and_not', 'Or', 'AND_NOT'])
    if (chance(0.15)) o.fields = allFields.filter(() => chance(0.5))
    if (chance(0.2)) { o.boost = {}; for (const f of allFields) if (chance(0.4)) o.boost[f] = pick([0, 0.5, 2, 3]) }
    if (chance(0.1)) o.weights = pick([{ fuzzy: 0.1 }, { prefix: 0.9 }, { fuzzy: 0.3, prefix: 0.6 }])
    if (chance(0.1)) o.bm25 = pick([{ k: 1.5, b: 0.5, d: 0.2 }, { k: 0.9, b: 0.9, d: 1 }])
    if (chance(0.1)) o.boostDocument = pick(['rank', 'n'])
    if (chance(0.08)) o.filter = pick([['eq', 'kind', 'a'], ['eq', 'rank', 3], ['idString'], ['minScore', 2]])
    if (chance(0.08)) o.boostTerm = 'index'
    if (depth < 2 && chance(0.05)) o.processTerm = pick(['stem', 'default'])
    return o
  }

  function query (depth = 0) {
    if (chance(0.05)) return '*'
    if (depth < 2 && chance(0.12)) {
      const q = { ...searchOpts(depth + 1), queries: [] }
      for (let n = 1 + int(3); n > 0; n--) q.queries.push(query(depth + 1))
      return q
    }
    return queryText()
  }

  let nextDoc = 0
  const live = new Map() // id -> document as added
  function doc () {
    const i = nextDoc++
    const d = { id: pick([i, `doc-${i}`, i * 10, `${i}`]) }
    if (chance(0.85)) d.title = words(1, 5)
    if (chance(0.9)) d.text = chance(0.1) ? '' : words(0, big ? 80 : 25)
    if (chance(0.3)) d.tags = chance(0.5) ? [pick(WORDS), pick(WORDS), null] : pick([true, 42, 3.5, null])
    if (chance(0.3)) d.n = pick([1984, 2, 0.5, -3, 1e21, null])
    if (chance(0.15)) d['2'] = words(1, 3)
    d.rank = 1 + int(5)
    if (chance(0.5)) d.kind = pick(['a', 'b'])
    if (chance(0.03)) delete d.rank
    return d
  }

  const ops = []
  for (let n = 5 + int(big ? 60 : 30); n > 0; n--) {
    const k = r()
    const ids = [...live.keys()]
    if (k < 0.25 || ids.length === 0) {
      const batch = []
      for (let m = 1 + int(6); m > 0; m--) {
        const d = doc()
        if ([...live.values()].some((x) => String(x.id) === String(d.id) && typeof x.id === typeof d.id)) continue
        live.set(d.id, d)
        batch.push(d)
      }
      ops.push(batch.length === 1 && chance(0.5) ? { op: 'add', document: batch[0] } : { op: 'addAll', documents: batch })
    } else if (k < 0.32) {
      const id = pick(ids)
      ops.push({ op: 'remove', document: live.get(id) })
      live.delete(id)
    } else if (k < 0.4) {
      const id = pick(ids)
      ops.push({ op: 'discard', id })
      live.delete(id)
    } else if (k < 0.44) {
      const chosen = ids.filter(() => chance(0.3))
      ops.push({ op: 'discardAll', ids: chosen })
      for (const id of chosen) live.delete(id)
    } else if (k < 0.5) {
      const id = pick(ids)
      const d = { ...doc(), id }
      live.set(id, d)
      ops.push({ op: 'replace', document: d })
    } else if (k < 0.53) {
      ops.push({ op: 'vacuum' })
    } else if (k < 0.55) {
      ops.push({ op: 'roundtrip' })
    } else if (k < 0.56) {
      ops.push({ op: 'removeAll' })
      live.clear()
    } else if (k < 0.565) {
      // removing a document that changed since it was added: MiniSearch warns
      const id = pick(ids)
      ops.push({ op: 'remove', document: { ...live.get(id), text: words(1, 4) } })
      live.delete(id)
    } else if (k < 0.57) {
      // an error: a duplicate ID or one that is not in the index
      ops.push(chance(0.5) && ids.length ? { op: 'add', document: { ...live.get(pick(ids)) } } : { op: 'discard', id: 'missing' })
    } else if (k < 0.85) {
      ops.push({ op: 'search', query: query(), options: searchOpts() })
    } else if (k < 0.95) {
      ops.push({ op: 'suggest', query: queryText(), options: chance(0.5) ? {} : searchOpts() })
    } else {
      ops.push({ op: 'stored', id: chance(0.8) && ids.length ? pick(ids) : 'missing' })
    }
  }
  if (chance(0.3)) options.searchOptions = searchOpts()
  if (chance(0.2)) options.autoSuggestOptions = searchOpts()
  const texts = []
  for (let n = int(4); n > 0; n--) texts.push(words(0, 6))
  return { options, ops, texts }
}

// -- the named functions -------------------------------------------------------

const FUNCTIONS = {
  processTerm: {
    default: (t) => t.toLowerCase(),
    stem: (t) => t.toLowerCase().replace(/s$/, ''),
    multi: (t) => t.length > 3 ? [t.toLowerCase(), t.toLowerCase().slice(0, 3)] : t.toLowerCase(),
    dropShort: (t) => t.length < 2 ? null : t.toLowerCase()
  },
  tokenize: { space: (text) => text.split(' ') }
}

function searchOptions (o) {
  const out = {}
  for (const [key, value] of Object.entries(o)) {
    if (key === 'queries') {
      out.queries = value.map(toQuery)
    } else if (key === 'prefix' && value === 'last') {
      out.prefix = (term, i, terms) => i === terms.length - 1
    } else if (key === 'fuzzy' && value === 'long') {
      out.fuzzy = (term) => term.length > 4 ? 0.3 : 0
    } else if (key === 'boostTerm') {
      out.boostTerm = (term, i) => 1 + i * 0.5
    } else if (key === 'boostDocument') {
      out.boostDocument = (id, term, stored) => stored && typeof stored[value] === 'number' ? stored[value] : 1
    } else if (key === 'filter') {
      const [kind, a, b] = value
      out.filter = kind === 'eq' ? (r) => r[a] === b
        : kind === 'idString' ? (r) => typeof r.id === 'string'
          : (r) => r.score >= a
    } else if (key === 'processTerm') {
      out.processTerm = FUNCTIONS.processTerm[value]
    } else {
      out[key] = value
    }
  }
  return out
}

function toQuery (q) {
  if (q === '*') return MiniSearch.wildcard
  if (typeof q === 'string') return q
  return searchOptions(q)
}

async function run (scenario) {
  const log = []
  const o = scenario.options
  const options = {
    fields: o.fields,
    storeFields: o.storeFields,
    autoVacuum: o.autoVacuum,
    logger: (level, message, code) => log.push([level, message, code ?? null])
  }
  if (o.processTerm) options.processTerm = FUNCTIONS.processTerm[o.processTerm]
  if (o.tokenize) options.tokenize = FUNCTIONS.tokenize[o.tokenize]
  if (o.searchOptions) options.searchOptions = searchOptions(o.searchOptions)
  if (o.autoSuggestOptions) options.autoSuggestOptions = searchOptions(o.autoSuggestOptions)

  let ms = new MiniSearch(options)
  const out = []
  const settle = async () => { while (ms.isVacuuming) await new Promise((resolve) => setTimeout(resolve, 1)) }
  for (const op of scenario.ops) {
    try {
      switch (op.op) {
        case 'add': ms.add(op.document); break
        case 'addAll': ms.addAll(op.documents); break
        case 'remove': ms.remove(op.document); break
        case 'discard': ms.discard(op.id); break
        case 'discardAll': ms.discardAll(op.ids); break
        case 'replace': ms.replace(op.document); break
        case 'vacuum': await ms.vacuum(); break
        case 'removeAll': ms.removeAll(); break
        case 'roundtrip': ms = MiniSearch.loadJSON(JSON.stringify(ms), options); break
        case 'search': out.push(ms.search(toQuery(op.query), searchOptions(op.options))); break
        case 'suggest': out.push(ms.autoSuggest(op.query, searchOptions(op.options))); break
        case 'stored': out.push(ms.getStoredFields(op.id) ?? null); break
      }
    } catch (e) {
      // A TypeError comes from an index corrupted by removing a changed document
      out.push({ error: e instanceof TypeError ? 'corrupt index' : e.message })
    }
    await settle()
    out.push([ms.documentCount, ms.dirtCount])
  }
  return JSON.stringify({
    out,
    log,
    tokens: scenario.texts.map((t) => MiniSearch.getDefault('tokenize')(t)),
    lower: scenario.texts.map((t) => MiniSearch.getDefault('processTerm')(t)),
    termCount: ms.termCount,
    index: JSON.stringify(ms)
  })
}

const lines = []
for (let seed = Number(first); seed < Number(first) + Number(count); seed++) {
  const scenario = make(rng(seed))
  lines.push(JSON.stringify({ seed, scenario, expected: await run(scenario) }))
}
process.stdout.write(lines.join('\n') + '\n')
