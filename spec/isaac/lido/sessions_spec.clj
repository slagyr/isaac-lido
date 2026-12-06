(ns isaac.lido.sessions-spec
  (:require [cheshire.core :as json]
            [isaac.agent.session.store.spi :as store]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [isaac.lido.sessions :as sut]
            [speclj.core :refer :all]))

(describe "Lido sessions"
  (with filesystem (fs/mem-fs))
  (with store* (nexus/-with-nested-nexus {:fs @filesystem} (store/create "/tmp/lido-spec" :memory)))
  (around [example] (nexus/-with-nested-nexus {:fs @filesystem} (example)))
  (with config {:crew {"cordelia" {} "atticus" {}} :defaults {:frequencies {:crew "cordelia"}}})

  (it "creates a titled Lido session with the chosen crew"
    (let [session (sut/create-session! @store* @config "Beacon" "atticus")]
      (should= "Beacon" (:title session))
      (should= "atticus" (:crew (store/get-session @store* (:id session))))
      (should= {:kind :lido} (:origin (store/get-session @store* (:id session))))
      (should= "Beacon" (:title (store/get-session @store* (:id session))))
      (should= #{} (store/tags-of (store/get-session @store* (:id session))))
      (should= [session] (sut/list-sessions @store*))))

  (it "refuses an unknown crew"
    (should= {:error "unknown crew: nobody"}
             (sut/create-session! @store* @config "Lost" "nobody")))

  (it "lists and opens sessions from other comms"
    (store/open-session! @store* "discord-417" {:crew "cordelia"})
    (should= "discord-417" (:id (first (sut/list-sessions @store*))))
    (should= "discord-417" (:id (sut/open-session @store* "discord-417")))
    (should= nil (:title (sut/open-session @store* "discord-417")))
    (should= nil (sut/open-session @store* "missing")))

  (it "lists every session newest first with its own title or nil"
    (store/open-session! @store* "harbor" {:crew "atticus" :title "Harbor watch"})
    (store/open-session! @store* "discord-417" {:crew "cordelia"})
    (store/update-session! @store* "harbor" {:updated-at "2026-12-02T10:00:00Z"})
    (store/update-session! @store* "discord-417" {:updated-at "2026-12-04T10:00:00Z"})
    (should= ["discord-417" "harbor"] (mapv :id (sut/list-sessions @store*)))
    (should= nil (:title (first (sut/list-sessions @store*))))
    (should= "Harbor watch" (:title (second (sut/list-sessions @store*)))))

  (it "reads the full conversation and ignores tool messages"
    (store/open-session! @store* "lido-beacon" {:crew "cordelia"})
    (store/append-message! @store* "lido-beacon" {:role "user" :content "Is it lit?"})
    (store/append-message! @store* "lido-beacon" {:role "assistant" :content [{:type "text" :text "Steady."}]})
    (store/append-message! @store* "lido-beacon" {:role "toolResult" :content "hidden"})
    (should= [{:role "user" :text "Is it lit?"} {:role "assistant" :text "Steady."}]
             (:messages (sut/open-session @store* "lido-beacon"))))

  (it "lists sorted crews and the configured default"
    (should= {:crews ["atticus" "cordelia"] :default "cordelia"} (sut/crews @config))))
