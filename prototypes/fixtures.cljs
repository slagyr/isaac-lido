(ns lido.proto.fixtures
  "Mock data for the prototypes: Marigold crews, sessions and turns. Every
   specimen and screen builds its page state from these."
  (:require [isaac.lido.ui.actions :as actions]))

(def now (.getTime (js/Date. "2026-12-07T15:00:00Z")))

(defn ago [minutes] (.toISOString (js/Date. (- now (* minutes 60000)))))

(def sessions
  [{:id "lido-beacon" :label "Check the beacon logs" :crew "cordelia" :updated (ago 2)}
   {:id "lido-seeds" :label "Seed catalog for spring" :crew "atticus" :updated (ago 95)}
   {:id "discord-417" :label "Is the north pier lantern out?" :crew "cordelia" :updated (ago 300)}
   {:id "lido-rota" :label "Lighthouse rota" :crew "bramble" :updated (ago 2900)}])

(def base
  {:token "proto" :now now :hour 10 :sessions sessions
   :crews ["cordelia" "atticus" "bramble"]
   :crew-updated {"cordelia" (ago 2) "atticus" (ago 95)}
   :crew-sessions {"cordelia" {:sessions (filterv #(= "cordelia" (:crew %)) sessions) :more true}
                   "atticus" {:sessions (filterv #(= "atticus" (:crew %)) sessions) :more false}
                   "bramble" {:sessions [] :more false}}
   :host-crew "cordelia" :new-crew "cordelia"})

(def harbor {:id "discord-417" :label "Is the north pier lantern out?" :crew "cordelia" :state "your-turn"})
(def seeds {:id "lido-seeds" :label "Seed catalog for spring" :crew "atticus" :state "your-turn" :failed true})
(def beacon {:id "lido-beacon" :label "Check the beacon logs" :crew "cordelia" :state "background"
             :commands [{:id "exec-1" :command "bb spec && bb features" :started (ago 0.7)}]
             :subagents [{:id "sub-tides" :label "Fetch the tide tables" :started (ago 1.1)}]})
(def many-commands
  (vec (map-indexed (fn [i c] {:id (str "exec-m" i) :command c :started (ago (+ 0.7 (* 1.3 i)))})
                    ["bb spec" "bb features" "tail -f logs/beacon.log" "ping -c 90 north-pier.example"])))
(def many-subagents
  (vec (map-indexed (fn [i [label status]] {:id (str "sub-m" i) :label label :status status :started (ago (+ 1.1 (* 0.8 i)))})
                    [["Fetch the tide tables" "running"] ["Read the fuel log" "running"] ["Count the gulls" "done"]
                     ["Check the fog horn" "running"] ["Survey the south pier" "failed"] ["Order lantern wicks" "running"]
                     ["Draft the winter rota" "done"] ["Compare ferry times" "running"]])))
(def crowded (assoc beacon :commands many-commands :subagents (filterv #(= "running" (:status %)) many-subagents)))
(def rota {:id "lido-rota" :label "Lighthouse rota" :crew "bramble" :state "working" :started (ago 2.2)})
(def active "A session in every state." [harbor seeds beacon rota])

(defn state
  "A page state: the page's initial state, the base mocks, then `overrides`."
  [overrides]
  (merge actions/initial-state base overrides))

(defn open
  "A page state with session lido-beacon open with cordelia, holding `messages`."
  ([messages] (open messages {}))
  ([messages overrides]
   (state (merge {:current "lido-beacon" :session-crew "cordelia" :messages messages
                  ;; older messages exist, so no "Start of the session" line
                  :session/before 1 :open-crew "cordelia"} overrides))))

(def read-result
  "(ns marigold.beacon)\n\n(defn lit? [beacon]\n  (= :on (:state beacon)))\n\n;; fuel is checked at dusk\n(def dusk-check 18)")

(def edit-result
  "@@ -12,7 +12,8 @@\n (defn lit? [beacon]\n-  (= :on (:state beacon)))\n+  (and (= :on (:state beacon))\n+       (pos? (:fuel beacon))))\n")

(def long-result
  (apply str (for [i (range 1 61)] (str "src/marigold/tender.clj:" i ": (refill! lantern-" i ")\n"))))

(def read-call {:role :tool :id "t1" :tool "fs__read" :summary "read src/marigold/beacon.clj" :status "ok" :result read-result})
(def grep-call {:role :tool :id "t2" :tool "fs__grep" :summary "grep \"fuel\" in src" :status "ok"
                :result "src/marigold/beacon.clj:6: ;; fuel is checked at dusk\nsrc/marigold/tender.clj:22:  (refill! fuel)"})
(def edit-call {:role :tool :id "t3" :tool "fs__edit" :summary "edit src/marigold/beacon.clj" :status "ok" :result edit-result})
(def spec-call {:role :tool :id "t4" :tool "exec__run" :summary "bb spec" :status "ok"
                :result "Finished in 0.41 seconds\n38 examples, 0 failures, 61 assertions"})
(def failed-call {:role :tool :id "t5" :tool "exec__run" :summary "bb features" :status "error"
                  :result "beacon.feature:14 Expected \"lit\" but was \"dark\""})
(def running-call {:role :tool :id "t6" :tool "web__fetch" :summary "fetch tide tables for Marigold Bay"})

(def ping-output
  (str "PING 127.0.0.1 (127.0.0.1): 56 data bytes\n"
       (apply str (map #(str "64 bytes from 127.0.0.1: icmp_seq=" % " ttl=64 time=0.08 ms\n") (range 60)))
       "\n60 packets transmitted, 60 packets received, 0.0% packet loss"))
(def ping-report {:role :report :id "r1" :command "ping -c 60 127.0.0.1" :status "ok" :result ping-output})
(def ping-conversation
  [{:role :user :text "Run a ping in the background and tell me when it's done."}
   {:role :tool :id "p1" :tool "exec__run" :summary "ping -c 60 127.0.0.1" :status "ok" :result "started"}
   {:role :assistant :text "Running in the background. I'll report when it finishes."}
   ping-report
   {:role :assistant :text "The ping is done: 60 sent, 60 received, no loss."}])
(def tools [read-call grep-call edit-call spec-call])

(def question {:role :user :text "Check the beacon logs. Was it lit all night?"})
(def ack {:role :ack :text "Checking last night's beacon logs now."})

(def reply
  "The beacon reported **lit** all night, but `lit?` only checked the switch. I made it check fuel too:\n\n```clojure\n(defn lit? [beacon]\n  (and (= :on (:state beacon))\n       (pos? (:fuel beacon))))\n```\n\nSpecs pass. Want me to add a dusk alert when fuel runs low?")

(def gherkin-reply
  "Here's a scenario for the dusk alert:\n\n```gherkin\nFeature: Dusk alerts\n  @wip\n  Scenario: low fuel at dusk raises an alert\n    Given the beacon has 3 hours of fuel\n    When dusk falls\n    Then the keeper is alerted \"Fuel low: 3 hours left\"\n```\n\n- It runs at the `dusk-check` hour\n- It alerts once per night\n- Below 1 hour it alerts again")

(def short-reply "Lit and steady all night. Fuel is at 60%.")
