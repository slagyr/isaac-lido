(ns lido.gallery.samples
  "Sample page states for the gallery. Each is a map merged over the page's
   initial state. Add one to try a new look against realistic content."
  (:require [isaac.lido.ui.actions :as actions]))

(def now (.getTime (js/Date. "2026-12-07T15:00:00Z")))

(defn- ago [minutes] (.toISOString (js/Date. (- now (* minutes 60000)))))

(def sessions
  [{:id "lido-beacon" :label "Check the beacon logs" :crew "cordelia" :updated (ago 2)}
   {:id "lido-seeds" :label "Seed catalog for spring" :crew "atticus" :updated (ago 95)}
   {:id "discord-417" :label "Is the north pier lantern out?" :crew "cordelia" :updated (ago 300)}
   {:id "lido-rota" :label "Lighthouse rota" :crew "bramble" :updated (ago 2900)}])

(def base
  {:token "gallery" :now now :hour 10 :sessions sessions
   :crews ["cordelia" "atticus" "bramble"] :host-crew "cordelia" :new-crew "cordelia"})

(def edit-result
  "@@ -12,7 +12,8 @@\n (defn lit? [beacon]\n-  (= :on (:state beacon)))\n+  (and (= :on (:state beacon))\n+       (pos? (:fuel beacon))))\n")

(def read-result
  "(ns marigold.beacon)\n\n(defn lit? [beacon]\n  (= :on (:state beacon)))\n\n;; fuel is checked at dusk\n(def dusk-check 18)")

(def tools
  [{:role :tool :id "t1" :tool "fs__read" :summary "read src/marigold/beacon.clj" :status "ok" :result read-result}
   {:role :tool :id "t2" :tool "fs__grep" :summary "grep \"fuel\" in src" :status "ok"
    :result "src/marigold/beacon.clj:6: ;; fuel is checked at dusk\nsrc/marigold/tender.clj:22:  (refill! fuel)"}
   {:role :tool :id "t3" :tool "fs__edit" :summary "edit src/marigold/beacon.clj" :status "ok" :result edit-result}
   {:role :tool :id "t4" :tool "exec__run" :summary "bb spec" :status "ok"
    :result "Finished in 0.41 seconds\n38 examples, 0 failures, 61 assertions"}])

(def reply
  "The beacon reported **lit** all night, but `lit?` only checked the switch. I made it check fuel too:\n\n```clojure\n(defn lit? [beacon]\n  (and (= :on (:state beacon))\n       (pos? (:fuel beacon))))\n```\n\nSpecs pass. Want me to add a dusk alert when fuel runs low?")

(def gherkin-reply
  "Here's a scenario for the dusk alert:\n\n```gherkin\nScenario: low fuel at dusk raises an alert\n  Given the beacon has 3 hours of fuel\n  When dusk falls\n  Then the keeper is alerted \"Fuel low: 3 hours left\"\n```\n\n- It runs at the `dusk-check` hour\n- It alerts once per night\n- Below 1 hour it alerts again")

(def conversation
  [{:role :user :text "Check the beacon logs. Was it lit all night?"}
   {:role :ack :text "Checking last night's beacon logs now."}])

(def all
  [{:key "home" :title "Home: a new session"
    :state {}}
   {:key "conversation" :title "Conversation: tools collapsed"
    :state {:current "lido-beacon" :session-crew "cordelia"
            :messages (-> conversation (into tools)
                          (conj {:role :assistant :text reply :model "sprint" :reason "everyday coding"}))}}
   {:key "tools-open" :title "Tools: a run opened, one result shown"
    :state {:current "lido-beacon" :session-crew "cordelia" :open-runs #{"t1"}
            :messages (-> conversation
                          (into (assoc-in tools [2 :open?] true))
                          (conj {:role :assistant :text reply}))}}
   {:key "tools-expanded" :title "Tools: expanded, with a failure"
    :state {:current "lido-beacon" :session-crew "cordelia" :tool-display :expanded
            :messages (-> conversation
                          (into (conj tools {:role :tool :id "t5" :tool "exec__run" :summary "bb features"
                                             :status "error" :open? true
                                             :result "beacon.feature:14 Expected \"lit\" but was \"dark\""}))
                          (conj {:role :assistant :text "One feature fails; looking at it."}))}}
   {:key "working" :title "Working: ack, tool running"
    :state {:current "lido-beacon" :session-crew "cordelia" :busy? true
            :ack "Checking last night's beacon logs now."
            :messages (into conversation [(first tools) {:role :tool :id "t2" :tool "fs__grep" :summary "grep \"fuel\" in src"}])}}
   {:key "long-reply" :title "Reply: markdown and Gherkin"
    :state {:current "lido-beacon" :session-crew "cordelia"
            :messages [{:role :user :text "Write a scenario for the dusk alert."}
                       {:role :assistant :text gherkin-reply :model "scholar"}]}}
   {:key "settings" :title "Settings open"
    :state {:current "lido-beacon" :session-crew "cordelia" :settings-open? true
            :messages conversation}}
   {:key "sign-in" :title "Sign in"
    :state {:token nil}}])

(defn state [sample]
  (merge actions/initial-state base (:state sample)))
