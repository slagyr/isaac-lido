(ns isaac.lido.ui.app-spec
  "Browser-only specs: real DOM rendering, real events, and widget scripts
   loaded over HTTP and evaluated by Scittle. The harness loads the fixture
   widgets before any spec runs and records what registered."
  (:require [isaac.lido.browser-harness :as harness]
            [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.app :as sut]
            [isaac.lido.ui.widgets :as widgets]
            [replicant.dom :as r]
            [speclj.core :refer [describe context it before should= should-contain should]]))

(defn- mounted []
  (let [el (js/document.createElement "div")]
    (r/set-dispatch! sut/dispatch!)
    (sut/render! el @sut/store)
    el))

(defn- text-of [el selector] (some-> (.querySelector el selector) .-textContent))

(describe "Lido page in the browser"

  (before (reset! sut/store (assoc actions/initial-state :token "phone-secret"))
          (widgets/clear!))

  (it "shows sign-in when no token is stored"
    (reset! sut/store actions/initial-state)
    (should= "Sign in" (text-of (mounted) ".sign-in button")))

  (it "signs in and persists the token"
    (.removeItem js/localStorage "isaac.lido/token")
    (let [el (js/document.createElement "div")]
      (sut/mount! el)
      (let [input (.querySelector el ".sign-in input")]
        (set! (.-value input) "phone-secret")
        (.dispatchEvent input (js/Event. "input" #js {:bubbles true}))
        (.dispatchEvent (.querySelector el ".sign-in form") (js/Event. "submit" #js {:bubbles true :cancelable true})))
      (should= "phone-secret" (.getItem js/localStorage "isaac.lido/token"))
      (should (.querySelector el ".sessions"))))

  (it "sends a bearer token for the widget list"
    (should= "Bearer phone-secret" @harness/widget-authorization))

  (it "rejects a refused token and returns to sign-in"
    (should= "That token was refused." (:auth-message @harness/rejected-state))
    (sut/dispatch! {} [[:auth/rejected]])
    (should= nil (:token @sut/store))
    (should= "That token was refused." (:auth-message @sut/store))
    (should= nil (.getItem js/localStorage "isaac.lido/token")))

  (it "renders the session list, conversation and composer into the DOM"
    (let [el (mounted)]
      (should= "No sessions yet." (text-of el ".sessions .empty"))
      (should (.querySelector el ".composer textarea"))
      (should= "Send" (text-of el ".composer button"))))

  (it "typing in the composer updates the draft through dispatch"
    (let [el       (mounted)
          textarea (.querySelector el ".composer textarea")]
      (set! (.-value textarea) "Ahoy, Cordelia")
      (.dispatchEvent textarea (js/Event. "input" #js {:bubbles true}))
      (should= "Ahoy, Cordelia" (:draft @sut/store))))

  (it "renders registered widgets in the widget panel"
    (widgets/register! :marigold/beacon {:title "Beacon" :render (fn [_] [:p "Lit"])})
    (let [el (mounted)]
      (should= "Beacon" (text-of el ".widgets h3"))
      (should= "Lit" (text-of el ".widgets p"))))

  (context "loading widgets from the server"

    (it "evaluates each listed widget script, which registers itself"
      (should= [:marigold/beacon] @harness/loaded-widget-ids))

    (it "skips a widget whose script fails to load and keeps going"
      (should-contain "Lido widget marigold/ghost failed to load: HTTP 404" (harness/console-output))))  (it "renders the session list loaded from the API"
    (should= "Beacon" (get-in @harness/loaded-state [:sessions 0 :title]))
    (should-contain "Beacon" @harness/loaded-dom))

  (it "choosing a session shows its conversation"
    (should= "Is the beacon lit?" (get-in @harness/opened-state [:messages 0 :text]))
    (should-contain "Is the beacon lit?" @harness/opened-dom))

  (it "sends the user's message and displays live chatter, a tool, and the settled reply"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon" :draft "Ahoy"))
    (sut/dispatch! {} [[:message/send]])
    (should= "Ahoy" (get-in @sut/store [:messages 0 :text]))
    (should= true (:busy? @sut/store))
    (sut/stream-event! {:type "chatter" :session "lido-beacon" :text "Lit "})
    (sut/stream-event! {:type "chatter" :session "lido-beacon" :text "bright"})
    (should= "Lit bright" (get-in @sut/store [:messages 1 :text]))
    (sut/stream-event! {:type "tool-call" :session "lido-beacon" :tool "fs__grep"})
    (should= "fs__grep" (text-of (mounted) ".tool-chip"))
    (sut/stream-event! {:type "reply" :session "lido-beacon" :text "All lit"})
    (should= "All lit" (get-in @sut/store [:messages 3 :text]))
    (sut/stream-event! {:type "turn-end" :session "lido-beacon"})
    (should= false (:busy? @sut/store)))

  (it "reconnects a dropped stream and reloads the open conversation"
    (should (> @harness/reconnected-count 1))
    (should= "Is the beacon lit?" (get-in @harness/reconnected-conversation [0 :text])))

  (it "searches the host and clears back to Lido's list"
    (should= "harbor" (get-in @harness/search-state [:sessions 0 :id]))
    (should= "lido-beacon" (get-in @harness/cleared-state [:sessions 0 :id])))

  (it "keeps an opened search result in Lido's list"
    (should= "harbor" (:current @harness/search-opened-state))
    (should= "harbor" (get-in @harness/search-opened-state [:sessions 0 :id])))

  (it "New chat posts and opens the new session"
    (should= "lido-new" (:current @harness/created-state))
    (should-contain "cordelia" @harness/created-request)
    (should= nil (.querySelector (mounted) "#session-title")))

)
