# 🍏 Isaac Lido 🏖️

A web interface for [Isaac](https://github.com/slagyr/isaac), served by
[isaac-http](https://github.com/slagyr/isaac-http). Named for a ship's lido
deck, the open deck where people gather and talk.

The page is a session client: a list of sessions, the conversation, and a panel of
**widgets** that other modules contribute. It is written in ClojureScript and
run in the browser by [Scittle](https://github.com/babashka/scittle), with
[Replicant](https://github.com/cjohansen/replicant) for rendering. There is
no build step: the module serves its `.cljs`/`.cljc` source and Scittle
interprets it.

**Status:** first slice. The page loads, lays out sessions, conversation and
widgets, and loads widgets from other modules. It does not talk to a crew
yet.

## What it contributes

- Doors on `:isaac.http/route` under `/lido`, all requiring the `:lido` scope
  (see the handbook chapter, `resources/isaac/lido/handbook.md`).
- The `:isaac.lido/widget` berth, and one example widget, `:lido/about`.

The page shell is public-eligible at `/lido`, `/lido/sessions/*`, and
`/lido/crews/*`. Add all three to the host's `http.public`, along with
`/lido/public/*`, `/lido/ui/*`, and `/lido/widget/*`. The API still requires
a Lido-scoped token. Session URLs can be bookmarked and refreshed.

## Writing a widget

A module contributes an entry to the berth in its `isaac-manifest.edn`:

```clojure
:isaac.lido/widget
{:marigold/beacon {:title "Beacon" :script "marigold/beacon_widget.cljs"}}
```

and ships the script on its classpath. The page loads it with Scittle, and
the script registers a render function from page state to hiccup:

```clojure
(ns marigold.beacon-widget
  (:require [isaac.lido.ui.widgets :as widgets]))

(widgets/register! :marigold/beacon
  {:title  "Beacon"
   :render (fn [state] [:p "Lit"])})
```

Widget scripts can use what the page loads: ClojureScript as Scittle
interprets it, Replicant hiccup, and anything in `isaac.lido.ui.*`.

## Layout

- `src/isaac/lido/` — the module: HTTP handlers and the widget registry.
- `src/isaac/lido/ui/` — the page's namespaces. `.cljc` files are pure and
  run under both Babashka and Scittle; `.cljs` files are browser-only.
- `resources/isaac/lido/public/` — the page shell, stylesheet and the vendored
  Scittle runtime.
- `spec-browser/` — the browser spec harness (speclj 3.14+ runs in Scittle as is).

## Development

Sibling checkouts expected for `:dev-local`:

```
plan/
  isaac-foundation/
  isaac-agent/
  isaac-http/
  isaac-lido/   # this repo
```

```sh
bb spec           # speclj under Babashka: server code and the .cljc page code
bb features       # gherclj features against a real Isaac HTTP server (JVM)
bb browser-spec   # the page's specs inside Scittle in headless Chrome
bb ci             # all of the above, plus the config-bypass lint
```

`bb browser-spec` needs Chrome or Chromium; set `CHROME=/path/to/chrome` if it
isn't found.

### Prototypes

`bb proto` serves Lido's prototypes at http://localhost:8791: a page per
component (messages, tool calls, replies, the working line, composer,
sidebar, top bar and settings, home, sign-in), each showing every state at
desktop and phone width, plus whole-page screens.

- **One tree.** Every specimen is the real view from `views.cljc` rendered
  from mock state (`prototypes/fixtures.cljs`) with the real CSS and skin.
  Change `lido.css` or `views.cljc` and reload; prototypes and product move
  together. Clicks apply the real actions to that specimen alone.
- **Keep the record.** When a component gains a state, add a section in
  `prototypes/pages.cljs`; keep the old ones.
- **What's new** (the first page) collects every section and screen marked
  `:new? true`, in every layout, for review. Drop the mark once it is reviewed.
- **Candidates** for a look sit side by side as sections, scoped in
  `prototypes/looks.css`. The chosen one moves into `lido.css`; the others go.
- **Proposals** sketch what isn't built yet (`prototypes/proposals.cljs`),
  from the page's own pieces and skin variables. When the real component
  lands, its section replaces the sketch.
- `prototypes/scratch.css` is for trying a style quickly; keep it empty on main.

## License

MIT
