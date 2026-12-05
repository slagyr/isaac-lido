(ns isaac.lido.chats-spec
  (:require [cheshire.core :as json]
            [isaac.agent.session.store.spi :as store]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [isaac.lido.chats :as sut]
            [speclj.core :refer :all]))

(describe "Lido chats"
  (with filesystem (fs/mem-fs))
  (with store* (nexus/-with-nested-nexus {:fs @filesystem} (store/create "/tmp/lido-spec" :memory)))
  (around [example] (nexus/-with-nested-nexus {:fs @filesystem} (example)))
  (with config {:crew {"cordelia" {} "atticus" {}} :defaults {:frequencies {:crew "cordelia"}}})

  (it "creates a titled Lido session with the chosen crew"
    (let [chat (sut/create-chat! @store* @filesystem "/tmp/lido-spec" @config "Beacon" "atticus")]
      (should= "Beacon" (:title chat))
      (should= "atticus" (:crew (store/get-session @store* (:id chat))))
      (should (store/has-tag? (store/get-session @store* (:id chat)) :lido))
      (should= [chat] (sut/list-chats @store* @filesystem "/tmp/lido-spec"))))

  (it "refuses an unknown crew"
    (should= {:error "unknown crew: nobody"}
             (sut/create-chat! @store* @filesystem "/tmp/lido-spec" @config "Lost" "nobody")))

  (it "does not expose other sessions"
    (store/open-session! @store* "discord-417" {:crew "cordelia"})
    (should= [] (sut/list-chats @store* @filesystem "/tmp/lido-spec"))
    (should= nil (sut/open-chat @store* @filesystem "/tmp/lido-spec" "discord-417")))

  (it "reads the full conversation and ignores tool messages"
    (store/open-session! @store* "lido-beacon" {:crew "cordelia" :tags #{:lido}})
    (store/append-message! @store* "lido-beacon" {:role "user" :content "Is it lit?"})
    (store/append-message! @store* "lido-beacon" {:role "assistant" :content [{:type "text" :text "Steady."}]})
    (store/append-message! @store* "lido-beacon" {:role "toolResult" :content "hidden"})
    (should= [{:role "user" :text "Is it lit?"} {:role "assistant" :text "Steady."}]
             (:messages (sut/open-chat @store* @filesystem "/tmp/lido-spec" "lido-beacon"))))

  (it "lists sorted crews and the configured default"
    (should= {:crews ["atticus" "cordelia"] :default "cordelia"} (sut/crews @config))))
