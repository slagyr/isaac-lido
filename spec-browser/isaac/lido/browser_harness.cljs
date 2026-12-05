(ns isaac.lido.browser-harness
  "Runs before the browser specs: loads the fixture widgets the harness server
   lists at /lido/api/widgets, records what registered and what failed, then
   arms speclj and runs every loaded spec."
  (:require [isaac.lido.ui.widgets :as widgets]
            [isaac.lido.ui.app :as app]
            [speclj.run.standard :as runner]))

(defonce loaded-widget-ids (atom nil))
(defonce widget-authorization (atom nil))
(defonce rejected-state (atom nil))

(defn console-output
  "Everything the page logged so far; index.html mirrors the console into #out."
  []
  (.-textContent (js/document.getElementById "out")))

(defn- run-specs! []
  (runner/arm)
  (let [failures (runner/run-specs :color false :reporters ["documentation"])]
    (println (str "LIDO-BROWSER-SPECS failures=" failures))))

(defn start! []
  (widgets/load! "phone-secret" (fn [] nil)
    (fn []
      (reset! loaded-widget-ids (mapv :id (widgets/render-all {})))
      (-> (js/fetch "/lido/api/observed")
          (.then #(.text %))
          (.then (fn [authorization]
                   (reset! widget-authorization authorization)
                   (.setItem js/localStorage "isaac.lido/token" "refused")
                   (add-watch app/store ::rejected
                              (fn [_ _ _ state]
                                (when (:auth-message state)
                                  (remove-watch app/store ::rejected)
                                  (reset! rejected-state state)
                                  (run-specs!))))
                   (app/mount! (js/document.createElement "div"))))))))
