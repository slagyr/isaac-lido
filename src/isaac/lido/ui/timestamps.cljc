(ns isaac.lido.ui.timestamps
  "Calendar labels in the reader's zone; never depend on the host's locale."
  )

(def months ["Jan" "Feb" "Mar" "Apr" "May" "Jun" "Jul" "Aug" "Sep" "Oct" "Nov" "Dec"])
(def weekdays ["Monday" "Tuesday" "Wednesday" "Thursday" "Friday" "Saturday" "Sunday"])

(defn millis [at]
  #?(:clj (.toEpochMilli (java.time.Instant/parse at))
     :cljs (.getTime (js/Date. at))))

(defn- parts [instant zone]
  #?(:clj (let [date (.atZone (java.time.Instant/ofEpochMilli instant) (java.time.ZoneId/of zone))]
            {:year (.getYear date) :month (.getMonthValue date) :day (.getDayOfMonth date)
             :weekday (nth weekdays (dec (.getValue (.getDayOfWeek date))))
             :hour (.getHour date) :minute (.getMinute date)})
     :cljs (let [formatter (js/Intl.DateTimeFormat. "en-US"
                                                 #js {:timeZone zone :year "numeric" :month "numeric" :day "numeric"
                                                      :weekday "long" :hour "numeric" :minute "2-digit" :hourCycle "h23"})
                 fields (into {} (map (fn [part] [(.-type part) (.-value part)])
                                      (array-seq (.formatToParts formatter (js/Date. instant)))))]
             {:year (js/Number (get fields "year")) :month (js/Number (get fields "month"))
              :day (js/Number (get fields "day")) :weekday (get fields "weekday")
              :hour (js/Number (get fields "hour")) :minute (js/Number (get fields "minute"))})))

(defn- epoch-day [{:keys [year month day]}]
  #?(:clj (.toEpochDay (java.time.LocalDate/of year month day))
     :cljs (/ (js/Date.UTC year (dec month) day) 86400000)))

(defn- time-text [{:keys [hour minute]}]
  (str (let [h (mod hour 12)] (if (zero? h) 12 h)) ":" (if (< minute 10) "0" "") minute
       " " (if (< hour 12) "AM" "PM")))

(defn- date-text [{:keys [month day year]} include-year?]
  (str (nth months (dec month)) " " day (when include-year? (str ", " year))))

(defn local-day [at zone]
  (epoch-day (parts (millis at) zone)))

(defn day-text [at now zone]
  (let [date (parts (millis at) zone)
        today (parts now zone)
        elapsed (- (epoch-day today) (epoch-day date))]
    (cond (zero? elapsed) "Today"
          (= 1 elapsed) "Yesterday"
          (and (> elapsed 1) (< elapsed 7)) (:weekday date)
          :else (date-text date (not= (:year date) (:year today))))))

(defn time-label [at zone]
  (time-text (parts (millis at) zone)))

(defn meta-time
  "A reply's time for its meta line: the time alone today, the day before it otherwise."
  [at now zone]
  (let [day (day-text at now zone)
        time (time-label at zone)]
    (if (= "Today" day) time (str day " " time))))
