# AGENTS.md — isaac-lido

Read the shared Isaac conventions first: `isaac/AGENTS.md` and `isaac/ISAAC.md`
in the [isaac](https://github.com/slagyr/isaac) repo (TDD, the bean workflow,
Marigold fixtures, public-repo rules). This file adds what is specific here.

## What this module is

A browser chat client for Isaac. The server side is ordinary Isaac module
code (`src/isaac/lido/*.clj`). The page is ClojureScript **interpreted in the
browser by Scittle** and rendered with **Replicant**. There is no build step.

## Writing page code

- Pure page code goes in `.cljc` under `src/isaac/lido/ui/`: views (state →
  hiccup), actions (state → state), widget rendering. It runs under both
  `bb spec` and Scittle, so test it with plain speclj specs in
  `spec/isaac/lido/ui/`.
- Browser-only code (DOM, `js/fetch`, Replicant mounting) goes in `.cljs`, or
  behind `#?(:cljs …)` in a `.cljc` file. Test it in
  `spec-browser/isaac/lido/ui/`.
- Every page namespace must be listed in `resources/isaac/lido/public/index.html`
  (in dependency order) and in `spec-browser/index.html`.
- Events are data: `{:on {:input [[:draft/set]]}}`. One dispatch function in
  `isaac.lido.ui.app` applies each action through `isaac.lido.ui.actions`.
  Don't put functions in event handlers.

### What Scittle gives you, and what it doesn't

- Available: `cljs.core`, `clojure.string`, `clojure.set`, `clojure.walk`,
  `replicant.dom`, and anything defined in `isaac.lido.ui.*`. JavaScript
  interop (`js/fetch`, `js/document`, promises with `.then`) works as usual.
- Not available: `core.async`, `clojure.data`, npm packages, and any library
  not vendored in `resources/isaac/lido/public/vendor/`. Ask before adding a
  vendored library.
- ClojureScript compiler forms (`js*`) and protocols extended to built-in
  types by name don't work in Scittle.
- A `declare`d var that was never bound is truthy in Scittle (nil in compiled
  ClojureScript). Give dynamic vars a value with `def`.
- `set!` on a JavaScript object's property from Scittle code doesn't take
  effect; do that kind of patching in plain JavaScript.

## Widgets

A widget is an entry on the `:isaac.lido/widget` berth (`{:title :script}`)
plus a classpath `.cljs` script that calls `isaac.lido.ui.widgets/register!`.
Render functions get the page state and return hiccup. They must not throw
for an empty state; if one does, the page shows an error box in its panel.

## Testing

```sh
bb spec           # fast; run after every change
bb features       # JVM; the HTTP doors in a real Isaac server
bb browser-spec   # headless Chrome; the page as a browser runs it
```

The browser specs load speclj's own sources from its jar (speclj runs in Scittle since 3.14); `spec-browser/index.html` lists them in speclj's documented load order.
Don't edit those files except to re-sync them with a speclj release.

Fixtures use the Marigold cast (`marigold/beacon`, Cordelia, …), never real
people, accounts or deployments.
