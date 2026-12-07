(ns lido.proto.proposals
  "Sketches of designs not built yet, drawn with the page's own views and
   skin variables. When the real component lands, its page section replaces
   the sketch here."
  (:require [isaac.lido.ui.views :as views]
            [lido.proto.fixtures :as f]))

;; ---- Timestamps -----------------------------------------------------------
;; Each message carries :at (UTC, with Z). Shown in the reader's time zone:
;; a day divider when the day changes ("Today · 1:58 PM"), a time label when
;; a message comes more than 10 minutes after the one before, and the full
;; time on hover (with the model note on replies). Tool runs, acks and notes
;; take a time but get no label of their own.

(def gap-ms (* 10 60 1000))

(defn- date [iso] (js/Date. iso))

(defn- time-label [d] (.toLocaleTimeString d js/undefined #js {:hour "numeric" :minute "2-digit"}))

(defn- day-label [d now]
  (let [today (js/Date. now)
        yesterday (js/Date. (- now 86400000))
        days (/ (- (.getTime today) (.getTime d)) 86400000)]
    (cond (= (.toDateString d) (.toDateString today)) "Today"
          (= (.toDateString d) (.toDateString yesterday)) "Yesterday"
          (< days 7) (.toLocaleDateString d js/undefined #js {:weekday "long"})
          :else (.toLocaleDateString d js/undefined #js {:month "short" :day "numeric"}))))

(defn- full-time [d]
  (.toLocaleString d js/undefined #js {:month "short" :day "numeric" :hour "numeric" :minute "2-digit"}))

(defn- labelled? [message] (#{:user :assistant :error} (keyword (:role message))))

(defn- with-hover [node d]
  ;; Adds the full time to a rendered message's hover title, before any model note.
  (if (and (vector? node) (map? (second node)))
    (update node 1 (fn [attrs] (assoc attrs :title (str (full-time d) (when-let [t (:title attrs)] (str " · " t))))))
    node))

(defn- rendered [state messages]
  ;; The real transcript view for just these messages, without its wrapper.
  (let [tree (views/transcript (assoc state :messages (vec messages) :session/before 1))]
    (mapcat #(if (seq? %) % [%]) (last tree))))

(defn timestamped-transcript [{:keys [messages now] :as state}]
  (let [units (mapcat (fn [run] (if (= :tool (keyword (:role (first run)))) [run] (map vector run)))
                      (partition-by #(= :tool (keyword (:role %))) messages))]
    (into [:section.transcript]
          (loop [units units prev nil out []]
            (if-let [unit (first units)]
              (let [message (first unit)
                    d (date (:at message))
                    new-day? (or (nil? prev) (not= (.toDateString d) (.toDateString prev)))
                    gap? (and prev (> (- (.getTime d) (.getTime prev)) gap-ms))
                    marks (cond
                            new-day? [[:div.prop-day [:span (day-label d now) " · " (time-label d)]]]
                            (and gap? (labelled? message)) [[:div.prop-time (time-label d)]]
                            :else [])
                    nodes (map #(with-hover % d) (rendered state unit))]
                (recur (rest units) d (-> out (into marks) (into nodes))))
              out)))))

(def ts-now (.getTime (js/Date. "2026-12-07T21:30:00Z")))

(defn- at [minutes-ago] (.toISOString (js/Date. (- ts-now (* minutes-ago 60000)))))

(defn ts-state [messages & [overrides]]
  (f/open messages (merge {:now ts-now} overrides)))

(def today-messages
  [(assoc f/question :at (at 92))
   (assoc f/ack :at (at 92))
   (assoc f/read-call :at (at 91)) (assoc f/grep-call :at (at 91))
   {:role :assistant :text f/short-reply :model "sprint" :reason "quick lookup" :at (at 90)}
   {:role :user :text "And the north pier lantern?" :at (at 88)}
   {:role :assistant :text "Lit, but its fuel is at 20%. I'd refill it before dusk." :model "sprint" :at (at 87)}
   {:role :user :text "Refill it, then log the fuel." :at (at 41)}
   {:role :assistant :text "Done: north lantern refilled, fuel logged at 100%." :model "sprint" :at (at 40)}])

(def across-days
  [{:role :user :text "Is the fog horn working?" :at (at (+ 1440 230))}
   {:role :assistant :text "Yes. Tested at 4:05, all three blasts clear." :model "sprint" :at (at (+ 1440 229))}
   {:role :user :text "Morning! Any trouble overnight?" :at (at 400)}
   {:role :assistant :text "Quiet night. The beacon stayed lit and the ferry docked on time." :model "sprint" :at (at 399)}])

(def older
  [{:role :user :text "Start the spring seed order." :at (at (* 1440 9))}
   {:role :assistant :text "Started: 12 varieties, ready for your review." :model "scholar" :at (at (* 1440 9))}
   {:role :user :text "Approve the seed order." :at (at (+ (* 1440 3) 300))}
   {:role :assistant :text "Approved and sent." :model "sprint" :at (at (+ (* 1440 3) 299))}
   {:role :user :text "Did the seeds arrive?" :at (at 15)}
   {:role :assistant :text "Yes, this morning. All 12 packets." :model "sprint" :at (at 14)}])

(def in-progress
  [{:role :user :text "Check the south pier too." :at (at 1)}
   (assoc f/ack :text "Heading to the south pier logs now." :at (at 1))
   (assoc f/read-call :at (at 0))
   (assoc f/running-call :at (at 0))])
