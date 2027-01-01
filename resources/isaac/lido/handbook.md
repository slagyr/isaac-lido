# isaac.lido — the web interface

Lido is a web page for talking to the crew, served by the HTTP host. Its name
comes from a ship's lido deck: the open deck where people gather and talk. The
page lists sessions on one side, the conversation in the middle, and configured widgets on
the other side. On a phone the session list moves behind the menu button.

The page lists and opens sessions, and sends messages in the open session.
The composer is always ready, even before a session is open. Return sends;
Shift+Return adds a line; Up in an empty composer recalls the last message.
On a phone the round send button is available too. The crew pill in the composer
selects a crew for new sessions; the optional default is remembered on this
device. In an open session the crew is fixed. Sending without an open session
creates one with the selected crew and immediately starts the turn.

## The page

**What it is.** Lido adds these doors to the HTTP host. The operator must
list the public-eligible page and script doors under `http.public`; the API
always requires the `:lido` scope:

| Method | Path | What it serves | Access |
|---|---|---|---|
| `GET` | `/lido` | The page shell | Public-eligible |
| `GET` | `/lido/sessions/*`, `/lido/crews/*` | Session and new-session page shells | Public-eligible |
| `GET` | `/lido/public/*` | The stylesheet and the vendored Scittle runtime | Public-eligible |
| `GET` | `/lido/ui/*` | The page's own ClojureScript namespaces, as source | Public-eligible |
| `GET` | `/lido/sign-in` | Listed sign-in methods and public client IDs | Public-eligible |
| `GET` | `/lido/api/me` | Signed-in person and sign-in method | `:lido` identity required |
| `GET` | `/lido/api/settings` | Effective page text with defaults | `:lido` token required |
| `GET` | `/lido/api/widgets` | The installed widgets, as JSON | `:lido` token required |
| `GET` | `/lido/widget/<id>` | One widget's script | Public-eligible |

The page is ClojureScript run in the browser by Scittle, an interpreter, so
the module serves source files and there is no build step. Lido never serves
a file outside its own folders: anything else under these paths answers 404.

**How to change it.** List `/lido`, `/lido/sessions/*`, `/lido/crews/*`, `/lido/public/*`, `/lido/ui/*`, and
`/lido/widget/*` under `http.public` in the HTTP host config. Open `/lido` in
a browser, mint a `:lido` token with a named principal, and paste it into the
page's Token field to sign in. The browser keeps the token in local storage
(`isaac.lido/token`); Sign out removes it. For example:

```
isaac http auth mint phone --scopes lido
```

### Sign-in methods

The optional `lido.sign-in` vector selects the methods offered by the page and
allowed on every `/lido/api/*` door. Without it, only `[:token]` is allowed.
`:token` means a pasted token for any `http.auth.principals` entry with the
`:lido` scope. Other names refer to rules defined **once** under
`http.auth.identity`; an unknown name fails config validation. An OIDC rule
can allow-list email claims and must grant `:lido`. For example:

```clojure
{:lido {:sign-in [:token :harbor-google]}
 :http {:public #{"/lido" "/lido/sign-in" "/lido/public/*" "/lido/ui/*"}
        :auth {:identity {:harbor-google
                          {:issuer "https://accounts.google.com"
                           :jwks "https://www.googleapis.com/oauth2/v3/certs"
                           :audience "<web OAuth client ID>"
                           :claims {:email_verified true :email #{"ada@harbor.test"}}
                           :principal {:name-claim :email :scopes #{:lido}}}}}}}
```

Open the `/lido/sign-in` door explicitly in `http.public` alongside the page
and scripts. For Google, create a **Web application** OAuth client in Google
Cloud at install time and list the host's origin (scheme, host, and port) as
an **authorized JavaScript origin**. Put its client ID in the rule's audience.
The browser uses the short-lived Google ID token as a bearer and refreshes it
before expiration; Lido does not mint a separate session token.

**How to verify.** Open `/lido` on the HTTP host in a browser. The session list reads "No sessions yet." if there are no sessions, and no widget panel appears until a widget is installed.

### Configurable page text

The host can override flavor text under `config:lido.text` without changing
layout or colors. `GET /lido/api/settings` (a `:lido` token is required)
returns the effective text map. Missing keys use the built-in defaults:

| Key | Default | Interpolation |
|---|---|---|
| `config:lido.text.title` | `Lido` | Page/header title |
| `config:lido.text.greeting` | `Good {part-of-day}` | morning, afternoon, evening |
| `config:lido.text.empty-line` | `{crew} is here. What's on your mind?` | Crew name |
| `config:lido.text.placeholder` | none (a `❯` prompt only) | Composer |
| `config:lido.text.starters` | `["What did the crew get done today?" "Anything waiting on me?" "Surprise me"]` | Starter prompts |

For example: `{:lido {:text {:title "Galley" :placeholder "What's cooking?"}}}`.

### Troubleshooting

- **The page stays on "Lido is starting…"**: the browser could not load or
  run the scripts. Open the browser's console; a failed `/lido/public/*` or
  `/lido/ui/*` request or a Scittle error names the cause.
- **401 on `/lido`**: the operator has not listed `/lido` in `http.public`.
  Check the other three page/script paths too.
- **"That token was refused."**: the token lacks `:lido` or was revoked.
  Mint another token with the `lido` scope and sign in again.

## Sessions

**What it is.** Lido's list contains sessions started in Lido and sessions opened
in Lido, most recently updated first. To find any other session on the host,
type its id, title, or crew into the search box (case-insensitive); opening a
result adds it to Lido's list. A blank search restores Lido's list. Sessions
without a title show their first user's first line (trimmed, at most 80
characters with an ellipsis if longer), or "New session" until a user speaks.
The real title remains the session's own `:title`, shared with
`isaac sessions set <id>.title`. The composer crew pill starts from the host default unless this browser remembers
a valid choice. New chat returns to the empty deck without a form. Lido-created sessions have origin `{:kind :lido}` and no
special tag. The conversation reads the full chronicle, including messages
from before compaction. Sending is available in any open session.

**Busy, or waiting for you.** A small icon on each crew and session in the
sidebar says what is going on, whichever comm the session came from:

- **Dot, your turn**: its last turn finished, nothing it started is still
  running, and you have not looked since. A red mark means that turn failed.
  Only sessions you started in Lido or wrote to from it can wait for you, so cron jobs and
  workers do not ask for you. A turn you stopped does not count. Having the
  session on a visible screen counts as looking; a hidden tab does not. This is
  kept on the host (`lido/unseen.edn`), so it is the same on every device and
  survives a restart.
- **Spinner, working**: a turn is running.
- **Clock, in the background**: no turn is running, but a command or sub-agent it
  started still is. You can write to it meanwhile. What a sub-agent does counts
  for the session that sent it. Background commands do not survive a restart.

A crew shows one icon for each thing its sessions are doing, and always lists the
busy and waiting ones. With the sidebar hidden, the button that opens it shows the
most pressing one. The open session shows its background commands and sub-agents as
chips beneath the message box; more than three fold into one line that opens. A turn
that starts by itself, such as a command's result, a sub-agent's report or a timer,
shows live like any other.

What a background command sends back shows as one folded line that says how it ended.
Open it to read the output.

All session API routes require a `:lido` token (never public). A Lido token
can read **every session's conversation** on the host; mint one only for
people authorized to read all of them:

| Method | Path | Behavior |
|---|---|---|
| `GET` | `/lido/api/sessions` | List Lido's own and opened sessions, most recently updated first |
| `GET` | `/lido/api/sessions?q=beacon` | Search all sessions (id, title, crew), up to 50 results |
| `POST` | `/lido/api/sessions` | Start a session with JSON `{}` (default crew) or `{"crew":"cordelia"}`; title optional |
| `GET` | `/lido/api/sessions/<id>` | Open any existing session and read user/assistant messages and paired tool calls |
| `POST` | `/lido/api/sessions/<id>/seen` | Say the reader has looked at the session, so it no longer waits for them |
| `GET` | `/lido/api/crews` | List sorted crew ids, the configured default, and the sessions that are busy or waiting (`active`) |

### Sign-in methods

The optional `lido.sign-in` vector selects the methods offered by the page and
allowed on every `/lido/api/*` door. Without it, only `[:token]` is allowed.
`:token` means a pasted token for any `http.auth.principals` entry with the
`:lido` scope. Other names refer to rules defined **once** under
`http.auth.identity`; an unknown name fails config validation. An OIDC rule
can allow-list email claims and must grant `:lido`. For example:

```clojure
{:lido {:sign-in [:token :harbor-google]}
 :http {:public #{"/lido" "/lido/sign-in" "/lido/public/*" "/lido/ui/*"}
        :auth {:identity {:harbor-google
                          {:issuer "https://accounts.google.com"
                           :jwks "https://www.googleapis.com/oauth2/v3/certs"
                           :audience "<web OAuth client ID>"
                           :claims {:email_verified true :email #{"ada@harbor.test"}}
                           :principal {:name-claim :email :scopes #{:lido}}}}}}}
```

Open the `/lido/sign-in` door explicitly in `http.public` alongside the page
and scripts. For Google, create a **Web application** OAuth client in Google
Cloud at install time and list the host's origin (scheme, host, and port) as
an **authorized JavaScript origin**. Put its client ID in the rule's audience.
The browser uses the short-lived Google ID token as a bearer and refreshes it
before expiration; Lido does not mint a separate session token.

**How to verify.** With a Lido-scoped token, request `/lido/api/sessions` and
check that the newly created title appears. Opening a session started by another
comm returns its conversation; a nonexistent id returns 404.

### Troubleshooting

- **A session is missing from the list**: search by its id, title, or crew. If
  search finds nothing, verify it exists on this host with `isaac sessions list`.
- **`unknown crew: <name>`**: the chosen crew does not exist under config
  `:crew`; select one from `/lido/api/crews`.

## Talking

**What happens when you send.** Type in the composer and press Return.
Shift+Return inserts a new line, and Up in an empty composer recalls your last
message. On a phone, use the round send button. Three starter prompts on the
empty deck send directly to the chosen crew. The page has a neutral Graphite & Sage skin following the device's color scheme; all motion
stops under reduced-motion preferences. Crew avatars and activity indicators
use stable colors derived from crew names. While a session opens its transcript shows the working dots and "Loading the conversation…"; every pane of a split view then opens at its newest message. Selecting text on the page copies it to the clipboard (not inside the composer or other fields) and a short "Copied to clipboard" note flashes at the bottom. While the crew works you can keep sending: each message waits above the composer, marked "Waiting for <Crew> to finish", and gets its own turn, in order, when the running one ends. To send it into the running turn instead, press Ctrl+Return (or Command+Return): everything waiting goes, in order, with whatever you have typed, and is marked "<Crew> will read this after the current step". The arrow beside the first one waiting, Send now, does the same, and is the way on a phone. Messages still waiting are there when you leave the session and come back. With the session open on several devices, what you send or send now on one shows on the others right away. Lido immediately displays your message and marks the session busy; if the server never takes it (it is restarting, or the network dropped) the message leaves the conversation, the working line stops, the text goes back in the composer and the flash says it was not sent. The
server answers `202` as soon as it starts the turn; it does not wait for the
model. The page reads a single authenticated `GET /lido/api/events` stream
(`application/x-ndjson`) shared by all its open pages. Each line is a JSON
object. `turn-start` marks the start; a `dispatch/ack` bulletin shows the
crew’s short italic acknowledgement once, beside its avatar in the
conversation; the working line keeps saying "<Crew> is working" and counts the
turn's time up each second. To stop the turn, press the square Stop button on that line, or press
Escape twice: the first Escape closes whatever is open, or asks "Press Escape
again to cancel the turn.", and any other key or a click takes the question back.
The line says "Stopping…" until the turn ends. Waiting messages still get their
turns, and a tool cut off by the stop is marked as not finished. The acknowledgement stays visible for this page visit
but is not saved to the chronicle. Compaction start shows a quiet note;
compaction failure shows its text. Other bulletins are ignored by the page.
`chatter` grows a pending assistant
message one `text` delta at a time; `tool-call` carries an id, a tool name, and a short human summary (not the raw
arguments). The `tool-result` event pairs by id with status and a short output excerpt.
Lido omits Agenda calls and results from both the live stream and session history,
including their positions in paged history. Ordinary messages and other tools still
appear to everyone with access to the session. Keep private details out of shared chat.
Consecutive tool calls fold into one muted line; click it to list each call,
then click a call to read its result. Errors open the run automatically and
mark the failed call in coral. While a call is running, the line shows a spinner.
The account menu opens a settings sheet choosing the default crew for new sessions,
including the host default. Close it with Escape, the close button, or a click
outside. That choice is stored as URL-encoded JSON in the `lido_settings` cookie
(scoped to `/lido`, one-year lifetime, SameSite=Lax, Secure over HTTPS).
The previous `isaac.lido/crew` local storage choice moves to the cookie on
first load; old tool display choices in the cookie are ignored. The sign-in
token remains in local storage and is never included in that cookie.
Reopening the session restores
these calls from the chronicle. Assistant replies render safe markdown (headings, lists,
links, quotes, emphasis and code fences); code and opened read/grep results
receive syntax colors (including Gherkin fences tagged `gherkin`, `feature`,
`cucumber`, or untagged fences beginning with a Gherkin heading or tag). Gherkin
keywords, tags, quoted strings and doc strings, comments, placeholders, and
table pipes reuse the skin's token colors without changing the copied text;
edit diffs mark added and removed lines. Reply HTML
stays text, never executable markup. `reply` settles the assistant
message; `turn-end` clears busy; `error` shows the failure text. A `heartbeat`
arrives every 15 seconds. Aside and reckoning are not sent to the page yet.

`POST /lido/api/sessions/<id>/messages` takes `{"text":"..."}` and requires a
`:lido` token. Blank text returns `400` with `{"error":"a message needs text"}`;
a nonexistent session returns `404`. Lido can send into a session another comm
started. **That turn's reply goes to Lido**, not the original comm. Queued
out-of-band records addressed to `:lido` publish a `reply` event even if no
page is connected; the transcript remains the durable source. Configure a
`comms` slot named `lido` (e.g. `{:comms {:lido {}}}`) to make the delivery
worker find the Lido comm for queued records.

On a busy session the message waits for the running turn to end. With
`"join":true` it joins that turn, after everything already waiting, which joins
too. `POST /lido/api/sessions/<id>/join` does that without a new message and
answers `{"joined":<count>}`. `GET /lido/api/sessions/<id>` lists what waits
under `waiting`.

Every accepted message goes out on the event stream as `sent`, before its turn
starts, with its text, attachments and sender, so every open page shows it. Behind
a running turn it carries `waits-for`: `turn`, or `step` when it joins. `joining`
says that what waits was given to the running turn. A page may send its own name
for itself as `page`; `sent` repeats it, and that page skips the message it
already shows.

`POST /lido/api/sessions/<id>/cancel` stops the session's running turn and
requires a `:lido` token. It answers `{"cancelled":true}`, or
`{"cancelled":false}` when nothing was running; a nonexistent session returns
`404`.

**A blocked session.** When a conversation got too long and couldn't be shortened
three times in a row, its session takes no more turns. Lido says so above the
message box, with a button that unblocks it. What was sent meanwhile is in the
conversation but is not answered by itself, so send it again.
`POST /lido/api/sessions/<id>/unblock` does the same as `isaac sessions unblock`
and answers `{"unblocked":true}`, or `{"unblocked":false}` when the session was
not blocked. `GET /lido/api/sessions/<id>` says why it is blocked under `blocked`.

**Not live yet.** Turns started elsewhere do not stream on this page. The
open conversation refreshes when a turn ends or the tab regains focus.
If the stream disconnects, the page reconnects with backoff and reloads the
open conversation.

### Troubleshooting

- **No reply appears:** in the browser network panel, check that
  `/lido/api/events` is connected and authenticated. Reopen the session to
  read the saved transcript.
- **404 when sending:** the session no longer exists on this host; refresh the
  session list and open an existing session.

## Widgets

**What it is.** A widget is a panel beside the sessions, contributed by any
module through the `:isaac.lido/widget` berth. Each entry is keyed by the
widget's id and names a title and the classpath path of a `.cljs` script.
After sign-in the page asks `/lido/api/widgets` what is installed, loads each
script, and the script registers a render function from page state to
hiccup. Lido ships no placeholder widget; the panel is absent unless a module
contributes a widget.

A widget that fails to load is skipped and reported in the browser console;
a widget that throws while rendering shows an error box in its own panel.
Either way the rest of the page keeps working.

**How to change it.** Install or remove the module that contributes the
widget. When two modules contribute the same widget id, the one later in
module order wins.

### Sign-in methods

The optional `lido.sign-in` vector selects the methods offered by the page and
allowed on every `/lido/api/*` door. Without it, only `[:token]` is allowed.
`:token` means a pasted token for any `http.auth.principals` entry with the
`:lido` scope. Other names refer to rules defined **once** under
`http.auth.identity`; an unknown name fails config validation. An OIDC rule
can allow-list email claims and must grant `:lido`. For example:

```clojure
{:lido {:sign-in [:token :harbor-google]}
 :http {:public #{"/lido" "/lido/sign-in" "/lido/public/*" "/lido/ui/*"}
        :auth {:identity {:harbor-google
                          {:issuer "https://accounts.google.com"
                           :jwks "https://www.googleapis.com/oauth2/v3/certs"
                           :audience "<web OAuth client ID>"
                           :claims {:email_verified true :email #{"ada@harbor.test"}}
                           :principal {:name-claim :email :scopes #{:lido}}}}}}}
```

Open the `/lido/sign-in` door explicitly in `http.public` alongside the page
and scripts. For Google, create a **Web application** OAuth client in Google
Cloud at install time and list the host's origin (scheme, host, and port) as
an **authorized JavaScript origin**. Put its client ID in the rule's audience.
The browser uses the short-lived Google ID token as a bearer and refreshes it
before expiration; Lido does not mint a separate session token.

**How to verify.** `/lido/api/widgets` lists every installed widget with its
id, title and script URL.

### Troubleshooting

- **A widget is missing from the page**: check `/lido/api/widgets`. If it is
  listed, the browser console says why its script failed to load. If it is
  not, its module is not loaded.
- **A widget shows "This widget failed"**: its render function threw; the
  message after the colon comes from the widget.

## Skins

Graphite & Sage is the default skin, served from
`/lido/public/skins/graphite-sage.css` before `lido.css`. It follows the
browser's `prefers-color-scheme` for light and dark. To design another skin,
provide one CSS file defining the same custom properties in `:root` and the
`@media (prefers-color-scheme: dark)` `:root`; replace the skin link in
`index.html`. No layout or page-code changes are needed. A runtime skin picker
or configuration hook is not yet available.

Required colors: `--bg`, `--sidebar`, `--panel`, `--ink`, `--muted`, `--line`,
`--accent`, `--user-bubble`, `--code-bg`, `--error`, `--crew-ink`, `--crew-0`
through `--crew-7`, `--tok-string`, `--tok-comment`, `--tok-number`,
`--tok-keyword`, `--diff-added`, `--diff-removed`, `--shadow-soft`,
`--shadow-menu`, `--shadow-mobile`, and `--star`. Crew colors are avatar
backgrounds; `--crew-ink` is their text. Make text on every background it
appears on readable at a contrast ratio of at least 4.5:1 in both modes.
