(ns isaac.lido.comm-spec
  (:require [isaac.agent.comm.protocol :as protocol]
            [isaac.agent.drive.observer :as observer]
            [clojure.string :as str]
            [isaac.foundation.logger :as log]
            [isaac.lido.comm :as sut]
            [speclj.core :refer :all]))

(defn without-at [events]
  (doseq [event events]
    (should (re-matches #"\d{4}-\d\d-\d\dT.*Z" (:at event))))
  (mapv #(dissoc % :at) events))

(describe "Lido comm"
  (it "publishes the live turn's outward events with summarized tool results"
    (let [events (atom [])
          channel (sut/channel #(swap! events conj %))]
      (protocol/on-turn-start channel "beacon" "Ahoy")
      (protocol/on-chatter channel "beacon" nil {:isaac.comm/text "Lit " :isaac.comm/format :preformatted})
      (protocol/on-tool-call channel "beacon" {:id "call-1" :name "fs__grep" :arguments {:pattern "lettuce" :path "src"}})
      (protocol/on-tool-result channel "beacon" {:id "call-1" :name "fs__grep"} "found lettuce")
      (protocol/on-reply channel "beacon" "Lit and steady.")
      (protocol/on-turn-end channel "beacon" {:response "Lit and steady."})
      (should= [{:type "turn-start" :session "beacon"}
                {:type "chatter" :session "beacon" :text "Lit "}
                {:type "tool-call" :session "beacon" :tool "fs__grep" :id "call-1" :summary "grep \"lettuce\" in src"}
                {:type "tool-result" :session "beacon" :tool "fs__grep" :id "call-1" :status "ok" :result "found lettuce"}
                {:type "reply" :session "beacon" :text "Lit and steady."}
                {:type "turn-end" :session "beacon"}] (without-at @events))))
  (it "names the answering model without inventing dispatch metadata"
    (let [events (atom []) channel (sut/channel #(swap! events conj %))]
      (protocol/on-turn-end channel "beacon" {:model "echo"})
      (should= [{:type "turn-end" :session "beacon" :model "echo"}] (without-at @events))))

  (it "counts the turn's tokens, prompt plus output, when its result reports usage"
    (let [events (atom []) channel (sut/channel #(swap! events conj %))]
      (protocol/on-turn-end channel "beacon" {:model "echo" :usage {:prompt-tokens 18000 :output-tokens 342}})
      (protocol/on-turn-end channel "beacon" {:model "echo" :usage {:prompt-tokens 0 :output-tokens 0}})
      (should= [{:type "turn-end" :session "beacon" :model "echo" :tokens 18342}
                {:type "turn-end" :session "beacon" :model "echo"}] (without-at @events))))

  (it "names the routed model and the dispatcher reason"
    (let [events (atom []) channel (sut/channel #(swap! events conj %))]
      (protocol/on-turn-end channel "beacon" {:model "echo" :dispatch {:model "echo" :reason "a plain question"}})
      (should= [{:type "turn-end" :session "beacon" :model "echo"
                 :dispatch "routed" :reason "a plain question"}] (without-at @events))))

  (it "names each dispatcher fallback without a routed reason"
    (doseq [fallback [:unreadable :ineligible :timeout :error]]
      (let [events (atom []) channel (sut/channel #(swap! events conj %))]
        (protocol/on-turn-end channel "beacon" {:model "echo" :dispatch {:fallback fallback}})
        (should= [{:type "turn-end" :session "beacon" :model "echo" :dispatch (name fallback)}] (without-at @events)))))

  (it "streams bulletins with their plain kind and preserves textless bulletins"
    (let [events (atom []) channel (sut/channel #(swap! events conj %))]
      (protocol/on-bulletin channel "beacon" {:kind :dispatch/ack :text "On it."})
      (protocol/on-bulletin channel "beacon" {:kind :compaction/start})
      (protocol/on-bulletin channel "beacon" {:kind :compaction/failure :message "Out of room"})
      (should= [{:type "bulletin" :session "beacon" :kind "dispatch/ack" :text "On it."}
                {:type "bulletin" :session "beacon" :kind "compaction/start" :text nil}
                {:type "bulletin" :session "beacon" :kind "compaction/failure" :text "Out of room"}] (without-at @events))))

  (it "omits calls, failures, results and summaries for the Agenda namespace"
    (let [events (atom [])
          channel (sut/channel #(swap! events conj %))]
      (doseq [tool ["agenda__record" "agenda__list"]]
        (let [call {:id "private" :name tool :arguments {"what" "check orders"}}]
          (protocol/on-tool-call channel "beacon" call)
          (protocol/on-tool-result channel "beacon" call "receipt")
          (protocol/on-tool-result channel "beacon" call "Error: unavailable")
          (should-be-nil (sut/tool-summary call))))
      (should= [] @events)))

  (it "summarizes familiar tools and keeps fallback summaries bounded"
    (should= "grep \"lettuce\" in src" (sut/tool-summary {:name "fs__grep" :arguments {:pattern "lettuce" :path "src"}}))
    (should= "grep \"lettuce\" in ." (sut/tool-summary {:name "fs__grep" :arguments {"pattern" "lettuce"}}))
    (should= "glob **/*.clj" (sut/tool-summary {:name "fs__glob" :arguments {:pattern "**/*.clj"}}))
    (should= "read src/a.clj" (sut/tool-summary {:name "fs__read" :arguments {:file_path "src/a.clj"}}))
    (should= "edit a.clj" (sut/tool-summary {:name "fs__edit" :arguments {:file_path "a.clj"}}))
    (should= "write a.clj" (sut/tool-summary {:name "fs__write" :arguments {:file_path "a.clj"}}))
    (should= "echo ahoy" (sut/tool-summary {:name "exec__run" :arguments {:command "echo ahoy\necho next"}}))
    (should= "https://example.org" (sut/tool-summary {:name "web__fetch" :arguments {:url "https://example.org"}}))
    (should= "deck chairs" (sut/tool-summary {:name "web__search" :arguments {:query "deck chairs"}}))
    (should= "other__tool first" (sut/tool-summary {:name "other__tool" :arguments (array-map :count 1 :first "first")}))
    (should= 80 (count (sut/tool-summary {:name "exec__run" :arguments {:command (apply str (repeat 200 "x"))}})))
    (should= 100 (count (sut/tool-summary {:name "other__tool" :arguments {:text (apply str (repeat 200 "x"))}}))))

  (it "excerpts output by line and character with a final ellipsis line"
    (should= "one\ntwo" (sut/result-excerpt "one\ntwo"))
    (should= (str (clojure.string/join "\n" (range 20)) "\n…")
             (sut/result-excerpt (clojure.string/join "\n" (range 22))))
    (should= (str (apply str (repeat 2000 "x")) "\n…")
             (sut/result-excerpt (apply str (repeat 2100 "x")))))

  (it "publishes errors before ending the turn"
    (let [events (atom []) channel (sut/channel #(swap! events conj %))]
      (protocol/on-turn-end channel "beacon" {:error "No model"})
      (should= [{:type "error" :session "beacon" :text "No model"}
                {:type "turn-end" :session "beacon"}] (without-at @events))))
  (it "publishes messages that joined the running turn when its next cycle starts"
    (let [events (atom []) channel (sut/channel #(swap! events conj %))]
      (with-redefs [sut/joined-messages (fn [id] (when (= "beacon" id) [{:id "m2" :role "user" :text "Second"}]))]
        (protocol/on-cycle-start channel "beacon" {:n 1})
        (should= [] @events)
        (protocol/on-cycle-start channel "beacon" {:n 2})
        (should= [{:type "joined" :session "beacon" :id "m2" :text "Second"}] (without-at @events)))))
  (it "never lets a failed look for joined messages reach the turn"
    (let [events (atom []) channel (sut/channel #(swap! events conj %))]
      (log/capture-logs
        (with-redefs [sut/joined-messages (fn [_] (throw (ex-info "no store" {})))]
          (protocol/on-cycle-start channel "beacon" {:n 2}))
        (should= [:lido/joined-messages-failed] (mapv :event @log/captured-logs)))
      (should= [] @events)))
  (it "delivers queued records even when nobody listens"
    (let [events (atom []) channel (sut/channel #(swap! events conj %))]
      (should= {:ok true} (protocol/send! channel {:session "beacon" :text "Notice"}))
      (should= [{:type "reply" :session "beacon" :text "Notice"}] (without-at @events)))))

(describe "Lido slash answers"
  (it "emits the bridge's chatter as a single named result, then ends the turn"
    (let [events (atom []) channel (sut/command-channel #(swap! events conj %) "model")]
      (protocol/on-chatter channel "beacon" nil {:isaac.comm/text "echo" :isaac.comm/format :preformatted})
      (protocol/on-turn-end channel "beacon" {})
      (should= [{:type "command" :session "beacon" :command "model" :text "echo"}
                {:type "turn-end" :session "beacon"}] (without-at @events)))))

(describe "sub-agent stream"
  (it "publishes the child start and failure on its parent's stream"
    (let [events (atom [])
          child {:id "scout" :parent "beacon" :origin {:kind :subagent} :label "Fetch tides"}
          obs (sut/subagent-observer #(swap! events conj %) (fn [id _turn-id] (when (= id "scout") child)))
          ctx {:session-key "scout"}]
      (observer/on-turn-started obs ctx)
      (observer/on-turn-ended obs ctx {:kind :error :reason "lost"})
      (should= [{:type "subagent" :session "beacon" :subagent "scout" :label "Fetch tides" :status "running"}
                {:type "subagent" :session "beacon" :subagent "scout" :label "Fetch tides" :status "failed"}]
               (without-at @events))))

  (it "names the child's crew and the session that spawned it"
    (let [events (atom [])
          child  {:id "scout" :parent "beacon" :label "Fetch tides" :crew "cordelia" :parent-label "Beacon watch"}]
      (observer/on-turn-started (sut/subagent-observer #(swap! events conj %) (constantly child)) {:session-key "Scout"})
      (should= [{:type "subagent" :session "beacon" :subagent "scout" :label "Fetch tides" :status "running"
                 :crew "cordelia" :parent-label "Beacon watch"}] (without-at @events))))

  (it "only reports completion when the resumed child finishes"
    (let [events (atom [])
          child  {:id "scout" :parent "beacon" :label "Fetch tides"}
          obs    (sut/subagent-observer #(swap! events conj %) (constantly child))
          ctx    {:session-key "scout"}]
      (observer/on-turn-ended obs ctx :suspended)
      (should= [] @events)
      (observer/on-turn-ended obs ctx :ok)
      (should= ["done"] (mapv :status @events)))))
