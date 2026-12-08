(ns lido.proto.screens
  "Whole-page screens: the full page in a few states, at desktop and phone
   width. For one part of the page in all its states, see the component
   pages (lido.proto.pages)."
  (:require [lido.proto.fixtures :as f]))

(def all
  [{:key "home" :title "Home: a new session"
    :state (f/state {})}
   {:key "conversation" :title "A conversation"
    :state (f/open (-> [f/question f/ack] (into f/tools)
                       (conj {:role :assistant :text f/reply :model "sprint" :reason "everyday coding"})))}
   {:key "working" :title "A turn in progress"
    :state (f/open [f/question f/ack f/read-call f/running-call]
                   {:busy? true :ack (:text f/ack)})}
   {:key "settings" :title "Settings open"
    :state (f/open [f/question f/ack] {:settings-open? true})}
   {:key "not-found" :title "Session not found"
    :state (f/state {:session/not-found "lido-gone"})}
   {:key "sign-in" :title "Sign in"
    :state (f/state {:token nil})}])
