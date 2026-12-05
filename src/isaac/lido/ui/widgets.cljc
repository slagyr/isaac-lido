(ns isaac.lido.ui.widgets
  "The page's side of the widget berth. A widget script, loaded at runtime,
   calls (register! id {:title … :render (fn [state] hiccup)}). The page asks
   the server which widgets are installed and loads each script.")

(defonce ^:private registry* (atom {}))

(defn register! [id {:keys [title render]}]
  (swap! registry* assoc (keyword id) {:id (keyword id) :title title :render render}))

(defn clear! [] (reset! registry* {}))

(defn- render-one [render state]
  (try
    (render state)
    (catch #?(:clj Exception :cljs :default) e
      [:p.widget-error (str "This widget failed: " (ex-message e))])))

(defn render-all
  "[{:id :title :view}] for every registered widget, in id order. A widget
   that throws gets an error box; the rest of the page still renders."
  [state]
  (->> (vals @registry*)
       (sort-by (comp str :id))
       (mapv (fn [{:keys [id title render]}]
               {:id id :title title :view (render-one render state)}))))

#?(:cljs
   (defn- error-message [e]
     (or (ex-message e) (some-> e .-message) (str e))))

#?(:cljs
   (defn load!
     "Fetch the installed widgets from the server and evaluate each script,
      in order, so each can register! itself. Calls `done` when all are loaded;
      a script that fails to load is reported in the console and skipped."
     [token rejected done]
     (let [headers #js {"Authorization" (str "Bearer " token)}]
       (letfn [(load-each [descriptions]
               (if-let [{:keys [id src]} (first descriptions)]
                 (-> (js/fetch src #js {:headers headers})
                     (.then (fn [response]
                              (if (.-ok response)
                                (.text response)
                                (throw (js/Error. (str "HTTP " (.-status response) " for " src))))))
                     (.then (fn [source]
                              (try (js/scittle.core.eval_string source)
                                   (catch :default e (js/console.error (str "Lido widget " id " failed to load: " (error-message e)))))
                              (load-each (rest descriptions))))
                     (.catch (fn [e]
                               (js/console.error (str "Lido widget " id " failed to load: " (error-message e)))
                               (load-each (rest descriptions)))))
                 (done)))]
       (-> (js/fetch "/lido/api/widgets" #js {:headers headers})
           (.then (fn [response]
                    (if (#{401 403} (.-status response))
                      (do (rejected) (done) nil)
                      (if (.-ok response)
                        (.json response)
                        (throw (js/Error. (str "HTTP " (.-status response) " for /lido/api/widgets")))))))
           (.then #(when % (load-each (get (js->clj % :keywordize-keys true) :widgets))))
           (.catch (fn [e]
                     (js/console.error (str "Lido could not list widgets: " (error-message e)))
                     (done))))))))
