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

  (before (reset! sut/store actions/initial-state)
          (widgets/clear!))

  (it "renders the chat list, conversation and composer into the DOM"
    (let [el (mounted)]
      (should= "No chats yet." (text-of el ".chats .empty"))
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
      (should-contain "Lido widget marigold/ghost failed to load: HTTP 404" (harness/console-output)))))
