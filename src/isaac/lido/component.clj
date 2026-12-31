(ns isaac.lido.component
  "Runs for as long as Isaac does: notes which sessions finish while nobody is
   looking, and tells open pages when what is busy or waiting changes."
  (:require [isaac.agent.drive.observer :as observer]
            [isaac.agent.session.store.spi :as store]
            [isaac.agent.tool.exec :as exec]
            [isaac.foundation.component.factory :as factory]
            [isaac.foundation.component.protocol :as component]
            [isaac.foundation.logger :as log]
            [isaac.lido.activity :as activity]
            [isaac.lido.comm :as comm]
            [isaac.lido.sessions :as sessions])
  (:import (java.util.concurrent Executors ScheduledExecutorService ThreadFactory TimeUnit)))

;; A command's end and the turn that reports it come moments apart, and turns often come
;; in bursts. Waiting this long shows pages where things settle, once.
(def ^:private settle-ms 150)

(defn- session-id [session-key]
  (:id (some-> (store/registered-store) (store/get-session session-key))))

(defn- turn-over! [{:keys [session-key content result]}]
  (activity/turn-over! session-key result)
  (when-let [id (session-id session-key)]
    (comm/announce-end! session-key id content result)))

(def turn-observer
  (reify observer/TurnObserver
    (on-turn-started [_ {:keys [session-key]}]
      (activity/turn-started! session-key)
      (when-let [id (session-id session-key)]
        (comm/announce-start! session-key id)))
    (on-turn-ended [_ ctx _] (turn-over! ctx))
    (on-turn-died [_ ctx _] (turn-over! ctx))))

(defn- publish-active! []
  (try
    (when (comm/listening?)
      (when-let [session-store (store/registered-store)]
        (comm/publish! {:type "active" :active (sessions/active session-store)})))
    (catch Exception e
      (log/ex :lido/active-failed e))))

(defn- settled
  "A function that calls `f` shortly after it is called, once however often it is called meanwhile."
  [^ScheduledExecutorService executor f]
  (let [due? (atom false)]
    (fn []
      (when (compare-and-set! due? false true)
        (.schedule executor ^Runnable (fn [] (reset! due? false) (f)) (long settle-ms) TimeUnit/MILLISECONDS)))))

(defrecord Activity [running]
  component/Component
  (start [this]
    (let [executor (Executors/newSingleThreadScheduledExecutor
                     (reify ThreadFactory
                       (newThread [_ task] (doto (Thread. task "lido-activity") (.setDaemon true)))))]
      (observer/attach! turn-observer)
      (exec/watch-commands! ::activity activity/changed!)
      (reset! running {:executor executor :unlisten (activity/listen! (settled executor (bound-fn* publish-active!)))}))
    this)
  (stop [this]
    (when-let [{:keys [executor unlisten]} @running]
      (unlisten)
      (exec/unwatch-commands! ::activity)
      (observer/detach! turn-observer)
      (.shutdownNow ^ScheduledExecutorService executor)
      (reset! running nil))
    this))

(defmethod factory/create :lido-activity [_ _] (->Activity (atom nil)))
