(ns isaac.lido.comm
  "Live, page-wide fan-out for Lido turns. No transcript state lives here."
  (:require [isaac.agent.comm.factory :as factory]
            [isaac.agent.comm.protocol :as comm]
            [isaac.agent.comm.render :as render]))

(defonce ^:private listeners (atom #{}))

(defn subscribe! [listener]
  (swap! listeners conj listener)
  #(swap! listeners disj listener))

(defn publish! [event]
  (doseq [listener @listeners]
    (try (listener event)
         (catch Throwable _ (swap! listeners disj listener)))))

(deftype LidoComm [publish])

(extend LidoComm comm/Comm
  (merge comm/defaults
         {:on-turn-start (fn [this session _] ((.-publish this) {:type "turn-start" :session session}))
          :on-chatter (fn [this session _ chunk]
                        ((.-publish this) {:type "chatter" :session session :text (render/chunk-text chunk)}))
          :on-tool-call (fn [this session call]
                          ((.-publish this) {:type "tool-call" :session session :tool (:name call)}))
          :on-tool-result (fn [this session call _]
                            ((.-publish this) {:type "tool-result" :session session :tool (:name call)}))
          :on-reply (fn [this session text]
                      ((.-publish this) {:type "reply" :session session :text (render/chunk-text text)}))
          :on-turn-end (fn [this session result]
                         (when-let [error (:error result)]
                           ((.-publish this) {:type "error" :session session :text (str (or (:message result) error))}))
                         ((.-publish this) {:type "turn-end" :session session}))
          :send! (fn [this record]
                   ((.-publish this) {:type "reply" :session (:session record)
                                      :text (or (:text record) (:content record) (:message record))})
                   {:ok true})}))

(defn channel [publish] (->LidoComm publish))
(defonce live (channel publish!))
(defmethod factory/create :lido [_ _] live)
