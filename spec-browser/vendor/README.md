# speclj for Scittle

The ClojureScript sources of [speclj](https://github.com/slagyr/speclj) 3.13.1,
patched so they run inside Scittle's interpreter. They are loaded only by the
browser spec harness (`spec-browser/index.html`), never put on a JVM or
Babashka classpath, so they can't shadow the real speclj.

Every change is marked with a `Scittle:` comment:

| File | Change | Why |
|---|---|---|
| `speclj/platform.cljs` | `dynamically-invoke` resolves the var | `js*` is a compiler form Scittle lacks |
| `speclj/platform.cljs` | `get-name` uses `ns-name` | Scittle's namespace objects differ |
| `speclj/components.cljc` | one `default` branch checks `seq?`/`vector?` | built-in types like `EmptyList` can't be named |
| `speclj/core.cljc` | defines `if-cljs` and `try-catch-anything` | they live in JVM-only `platform.clj` |
| several | `(def ^:dynamic *x* nil)` instead of `declare` | an unbound var is truthy in Scittle |
| `clojure/data.cljs` | a minimal `diff` | Scittle doesn't bundle `clojure.data` |

The ClojureScript runner also needs `(speclj.run.standard/arm)` before
`run-specs`; the harness does that.

Once speclj supports Scittle itself, delete this folder and load speclj's own
sources.
