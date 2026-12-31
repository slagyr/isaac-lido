(ns isaac.lido.activity-spec
  (:require [isaac.agent.drive.observer :as observer]
            [isaac.agent.session.store.spi :as store]
            [isaac.foundation.component.factory :as factory]
            [isaac.foundation.component.protocol :as component]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [isaac.lido.activity :as sut]
            [isaac.lido.sessions :as sessions]
            [isaac.lido.comm :as comm]
            [isaac.lido.component :as lido-component]
            [isaac.agent.comm.protocol :as channel]
            [speclj.core :refer :all]))

(def root "/tmp/lido-activity")

(describe "Lido's word on what is busy or waiting"
  (with store* (store/create root :memory))
  (around [example]
    (nexus/-with-nested-nexus {:fs (fs/mem-fs) :root root}
      (reset! @#'sut/over {})
      (with-redefs [store/registered-store (fn [] @store*)]
        (store/open-session! @store* "beacon" {:crew "cordelia" :origin {:kind :lido}})
        (store/open-session! @store* "nightly" {:crew "cordelia" :origin {:kind :cron}})
        (store/claim-running-turn! @store* "beacon" "cordelia" "turn-1")
        (example))))

  (it "keeps a finished session waiting until the reader looks, and marks a failure"
    (sut/turn-over! "beacon" {:content "Lit."})
    (should= ["beacon"] (keys (sut/unseen)))
    (should (java.time.Instant/parse (get-in (sut/unseen) ["beacon" :finished-at])))
    (sut/seen! "beacon")
    (should= {} (sut/unseen))
    (sut/turn-started! "beacon")
    (sut/turn-over! "beacon" {:error :llm-error :message "No oil"})
    (should= true (get-in (sut/unseen) ["beacon" :failed])))

  (it "says a turn is over once, so a look in between is not undone"
    (sut/turn-over! "beacon" {})
    (sut/seen! "beacon")
    (sut/turn-over! "beacon" {})
    (should= {} (sut/unseen)))

  (it "does not wait for the reader after a turn they stopped or one that will resume"
    (sut/turn-over! "beacon" {:stopReason "cancelled"})
    (should= {} (sut/unseen))
    (sut/turn-started! "beacon")
    (sut/turn-over! "beacon" {:ended-by :suspended})
    (should= {} (sut/unseen))
    (should= 1 (count (sut/running-turns @store*))))

  (it "leaves out a turn that is over but still holds its claim"
    (should= 1 (count (sut/running-turns @store*)))
    (sut/turn-over! "beacon" {})
    (should= [] (sut/running-turns @store*))
    (sut/turn-started! "beacon")
    (should= 1 (count (sut/running-turns @store*))))

  (it "opens a session as not busy once its turn is over, though the claim is still held"
    (should= true (:busy (sessions/open-session @store* "beacon")))
    (sut/turn-over! "beacon" {})
    (should= true (store/running-turn? @store* "beacon"))
    (should= false (:busy (sessions/open-session @store* "beacon"))))

  (it "waits for the reader only in sessions they started or wrote to, never in a sub-agent's"
    (sut/turn-over! "nightly" {})
    (should= {} (sut/unseen))
    (sut/remember-opened! "nightly")
    (sut/turn-started! "nightly")
    (sut/turn-over! "nightly" {:error :llm-error})
    (should= {} (sut/unseen))
    (sut/remember-written! "nightly")
    (sut/turn-started! "nightly")
    (sut/turn-over! "nightly" {})
    (should= ["nightly"] (keys (sut/unseen)))
    (store/open-session! @store* "scout" {:crew "cordelia" :origin {:kind :subagent} :parent "beacon"})
    (sut/remember-written! "scout")
    (sut/turn-over! "scout" {})
    (should= ["nightly"] (keys (sut/unseen))))

  (it "never lets a listener's trouble reach the turn it listens to"
    (let [stop! (sut/listen! (fn [] (throw (ex-info "torn sail" {}))))]
      (try (sut/turn-over! "beacon" {})
           (should= ["beacon"] (keys (sut/unseen)))
           (finally (stop!)))))

  (it "tells open pages of a turn no page asked for, and of Lido's own only once"
    (let [events (atom [])
          leave! (comm/subscribe! #(swap! events conj (dissoc % :at)))
          ctx {:session-key "beacon" :content "The bilge is dry." :result {:model "echo"}}]
      (try
        (observer/on-turn-started lido-component/turn-observer ctx)
        (observer/on-turn-ended lido-component/turn-observer ctx :ok)
        (should= [{:type "turn-start" :session "beacon" :unprompted true}
                  {:type "reply" :session "beacon" :text "The bilge is dry."}
                  {:type "turn-end" :session "beacon" :model "echo"}] @events)
        (reset! events [])
        (channel/on-turn-start comm/live "beacon" "Lit?")
        (observer/on-turn-started lido-component/turn-observer ctx)
        (channel/on-turn-end comm/live "beacon" {:model "echo"})
        (observer/on-turn-ended lido-component/turn-observer ctx :ok)
        (should= [{:type "turn-start" :session "beacon"} {:type "turn-end" :session "beacon" :model "echo"}] @events)
        (finally (leave!)))))

  (it "sends the active list once things settle, for as long as the component runs"
    (let [lists (atom [])
          leave! (comm/subscribe! #(when (= "active" (:type %)) (swap! lists conj (mapv (juxt :id :state) (:active %)))))
          activity (component/start (factory/create :lido-activity {}))
          settle! #(Thread/sleep 400)]
      (try
        (sut/turn-over! "beacon" {})
        (sut/changed!)
        (settle!)
        (should= [[["beacon" "your-turn"]]] @lists)
        (component/stop activity)
        (sut/changed!)
        (settle!)
        (should= 1 (count @lists))
        (finally (component/stop activity) (leave!))))))
