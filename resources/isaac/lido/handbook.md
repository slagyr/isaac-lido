# isaac.lido — the web interface

Lido is a web page for talking to the crew, served by the HTTP host. Its name
comes from a ship's lido deck: the open deck where people gather and talk. The
page lists chats on one side, the conversation in the middle, and widgets on
the other side. On a phone the three stack vertically.

This version is the first slice. The page loads and shows its layout and
widgets, but it does not send messages to a crew yet; the composer stays
disabled and says so.

## The page

**What it is.** Lido adds these doors to the HTTP host. The operator must
list the public-eligible page and script doors under `http.public`; the API
always requires the `:lido` scope:

| Method | Path | What it serves | Access |
|---|---|---|---|
| `GET` | `/lido` | The page shell | Public-eligible |
| `GET` | `/lido/public/*` | The stylesheet and the vendored Scittle runtime | Public-eligible |
| `GET` | `/lido/ui/*` | The page's own ClojureScript namespaces, as source | Public-eligible |
| `GET` | `/lido/api/widgets` | The installed widgets, as JSON | `:lido` token required |
| `GET` | `/lido/widget/<id>` | One widget's script | Public-eligible |

The page is ClojureScript run in the browser by Scittle, an interpreter, so
the module serves source files and there is no build step. Lido never serves
a file outside its own folders: anything else under these paths answers 404.

**How to change it.** List `/lido`, `/lido/public/*`, `/lido/ui/*`, and
`/lido/widget/*` under `http.public` in the HTTP host config. Open `/lido` in
a browser, mint a `:lido` token with a named principal, and paste it into the
page's Token field to sign in. The browser keeps the token in local storage
(`isaac.lido/token`); Sign out removes it. For example:

```
isaac http auth mint phone --scopes lido
```

**How to verify.** Open `/lido` on the HTTP host in a browser. The chat list
reads "No chats yet." and the widget panel shows "About Lido".

### Troubleshooting

- **The page stays on "Lido is starting…"**: the browser could not load or
  run the scripts. Open the browser's console; a failed `/lido/public/*` or
  `/lido/ui/*` request or a Scittle error names the cause.
- **401 on `/lido`**: the operator has not listed `/lido` in `http.public`.
  Check the other three page/script paths too.
- **"That token was refused."**: the token lacks `:lido` or was revoked.
  Mint another token with the `lido` scope and sign in again.

## Widgets

**What it is.** A widget is a panel beside the chats, contributed by any
module through the `:isaac.lido/widget` berth. Each entry is keyed by the
widget's id and names a title and the classpath path of a `.cljs` script.
After sign-in the page asks `/lido/api/widgets` what is installed, loads each
script, and the script registers a render function from page state to
hiccup. Lido ships one example, `:lido/about`.

A widget that fails to load is skipped and reported in the browser console;
a widget that throws while rendering shows an error box in its own panel.
Either way the rest of the page keeps working.

**How to change it.** Install or remove the module that contributes the
widget. When two modules contribute the same widget id, the one later in
module order wins.

**How to verify.** `/lido/api/widgets` lists every installed widget with its
id, title and script URL.

### Troubleshooting

- **A widget is missing from the page**: check `/lido/api/widgets`. If it is
  listed, the browser console says why its script failed to load. If it is
  not, its module is not loaded.
- **A widget shows "This widget failed"**: its render function threw; the
  message after the colon comes from the widget.
