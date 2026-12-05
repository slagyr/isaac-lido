(ns isaac.lido.browser-harness
  "Runs before the browser specs: loads the fixture widgets the harness server
   lists at /lido/api/widgets, records what registered and what failed, then
   arms speclj and runs every loaded spec."
  (:require [isaac.lido.ui.widgets :as widgets]
            [speclj.run.standard :as runner]))

(defonce loaded-widget-ids (atom nil))

(defn console-output
  "Everything the page logged so far; index.html mirrors the console into #out."
  []
  (.-textContent (js/document.getElementById "out")))

(defn start! []
  (widgets/load!
    (fn []
      (reset! loaded-widget-ids (mapv :id (widgets/render-all {})))
      (runner/arm)
      (let [failures (runner/run-specs :color false :reporters ["documentation"])]
        (println (str "LIDO-BROWSER-SPECS failures=" failures))))))
