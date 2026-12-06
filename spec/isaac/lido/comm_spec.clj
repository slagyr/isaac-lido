(ns isaac.lido.comm-spec
  (:require [isaac.agent.comm.protocol :as protocol]
            [isaac.lido.comm :as sut]
            [speclj.core :refer :all]))

(describe "Lido comm"
  (it "publishes the live turn's outward events without tool payloads"
    (let [events (atom [])
          channel (sut/channel #(swap! events conj %))]
      (protocol/on-turn-start channel "beacon" "Ahoy")
      (protocol/on-chatter channel "beacon" nil {:isaac.comm/text "Lit " :isaac.comm/format :preformatted})
      (protocol/on-tool-call channel "beacon" {:name "fs__grep" :arguments {:secret "no"}})
      (protocol/on-tool-result channel "beacon" {:name "fs__grep"} {:secret "no"})
      (protocol/on-reply channel "beacon" "Lit and steady.")
      (protocol/on-turn-end channel "beacon" {:response "Lit and steady."})
      (should= [{:type "turn-start" :session "beacon"}
                {:type "chatter" :session "beacon" :text "Lit "}
                {:type "tool-call" :session "beacon" :tool "fs__grep"}
                {:type "tool-result" :session "beacon" :tool "fs__grep"}
                {:type "reply" :session "beacon" :text "Lit and steady."}
                {:type "turn-end" :session "beacon"}] @events)))
  (it "publishes errors before ending the turn"
    (let [events (atom []) channel (sut/channel #(swap! events conj %))]
      (protocol/on-turn-end channel "beacon" {:error "No model"})
      (should= [{:type "error" :session "beacon" :text "No model"}
                {:type "turn-end" :session "beacon"}] @events)))
  (it "delivers queued records even when nobody listens"
    (let [events (atom []) channel (sut/channel #(swap! events conj %))]
      (should= {:ok true} (protocol/send! channel {:session "beacon" :text "Notice"}))
      (should= [{:type "reply" :session "beacon" :text "Notice"}] @events))))
