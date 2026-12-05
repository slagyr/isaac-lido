(ns isaac.lido.widgets
  "Registry behind the :isaac.lido/widget berth. A widget is a title plus a
   classpath .cljs script; the page fetches the list, then loads each script,
   which registers its view with the page.")

(defonce ^:private registry* (atom {}))

(defn register-widget-entry!
  "Per-entry factory for the :isaac.lido/widget berth: `[id {:title :script}]`.
   A later module contributing the same id wins (named-entity override)."
  [[id {:keys [title script]}]]
  (swap! registry* assoc id {:id id :title title :script script}))

(defn widget [id] (get @registry* id))

(defn widgets []
  (->> (vals @registry*) (sort-by (comp str :id)) vec))

(defn clear! [] (reset! registry* {}))

(defn- id-path [id]
  (if (namespace id) (str (namespace id) "/" (name id)) (name id)))

(defn page-descriptions
  "What the page needs to load each widget: its id, title and script URL."
  []
  (mapv (fn [{:keys [id title]}]
          {:id (id-path id) :title title :src (str "/lido/widget/" (id-path id))})
        (widgets)))
