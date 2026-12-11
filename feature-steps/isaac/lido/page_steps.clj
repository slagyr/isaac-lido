(ns isaac.lido.page-steps
  (:require [clojure.string :as str]
            [clojure.edn :as edn]
            [gherclj.core :as g :refer [defgiven defwhen defthen helper!]]
            [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.views :as views]))

(helper! isaac.lido.page-steps)

(defn reply [crew text]
  (g/assoc! :page (-> actions/initial-state
                      (assoc :token "feature-token" :current "reply" :session-crew crew)
                      (actions/apply-action [:stream/event]
                                            {:value {:type "reply" :session "reply" :text text}}))))

(defn open-page [session crew]
  (g/assoc! :page (assoc actions/initial-state :token "feature-token" :current session :session-crew crew)))


(defn messages [table]
  (g/update! :page assoc :messages
             (mapv (fn [row]
                     (let [m (zipmap (map keyword (:headers table)) row)]
                       (cond-> {:role (keyword (:role m))}
                         (seq (:id m)) (assoc :id (:id m))
                         (seq (:tool m)) (assoc :tool (:tool m))
                         (seq (:summary m)) (assoc :summary (:summary m))
                         (seq (:status m)) (assoc :status (:status m))
                         (seq (:text m)) (assoc :text (:text m))
                         (seq (:sender m)) (assoc :sender (:sender m))
                         (seq (:model m)) (assoc :model (:model m))
                         (seq (:tokens m)) (assoc :tokens (parse-long (:tokens m)))
                         (seq (:at m)) (assoc :at (:at m))))) (:rows table))))

(defn draft-lines [lines]
  (g/update! :page actions/apply-action [:draft/set] {:value (str/join "\n" (repeat lines "draft"))}))

(defn draft-text [text]
  (g/update! :page actions/apply-action [:draft/set] {:value text}))

(defn reader-distance [distance]
  (g/update! :page actions/apply-action [:transcript/scrolled] {:value distance}))

(declare render-page elements)

(defn stream-event [table]
  (let [event (into {} (map (fn [[k v]] [(keyword k) v]) (map vector (:headers table) (first (:rows table)))))]
    (g/update! :page actions/apply-action [:stream/event] {:value event})
    (render-page)))

(defn textarea-rows [rows]
  (g/should= rows (:rows (second (first (elements "textarea"))))))

(defn pinned []
  (g/should= true (:transcript/pinned? (g/get :page))))

(defn not-pinned []
  (g/should= false (:transcript/pinned? (g/get :page))))


(defn render-page []
  (g/assoc! :page-tree (views/page (g/get :page) [])))

(defn apply-page-action
  ([action] (apply-page-action action nil))
  ([action value]
   (when-not (g/get :page)
     (g/assoc! :page (assoc actions/initial-state :token "feature-token")))
   (g/update! :page actions/apply-action (edn/read-string action)
              (cond-> {} value (assoc :value (edn/read-string value))))
   (render-page)))
(defn sessions [table]
  (g/assoc! :page (assoc actions/initial-state :token "feature-token"
                         :sessions (mapv #(zipmap (map keyword (:headers table)) %) (:rows table))
                         :crews (vec (distinct (map #(nth % 2) (:rows table)))))))


(defn- elements [selector]
  (let [[tag & classes] (str/split selector #"\.")]
    (filter (fn [node]
              (and (vector? node) (keyword? (first node))
                   (let [[node-tag & node-classes] (str/split (name (first node)) #"\.")
                         attr-classes (str/split (or (:class (second node)) "") #"\s+")]
                     (and (= tag node-tag)
                          (every? (set (concat node-classes attr-classes)) classes)))))
            (tree-seq #(or (vector? %) (seq? %)) seq (g/get :page-tree)))))

(defn- full-text [node]
  (apply str (filter string? (tree-seq #(or (vector? %) (seq? %)) seq node))))

(defn page-shows [table]
  (doseq [row (:rows table)
          :let [expected (zipmap (:headers table) row)
                selector (get expected "element")]]
    (g/should (some (fn [node]
                      (and (= (get expected "text")
                              (str/trim (if (str/starts-with? selector "li.tool-call")
                                          (some->> (tree-seq #(or (vector? %) (seq? %)) seq node)
                                                   (filter (fn [n] (and (vector? n) (= :span.tool-summary (first n)))))
                                                   first full-text)
                                          (full-text node))))
                           (every? (fn [key] (or (not (contains? expected key))
                                                 (= (get expected key) (get (second node) (keyword key)))))
                                   ["href" "target"])
                           (or (not (contains? expected "background-color"))
                               (= (get expected "background-color")
                                  (get-in node [1 :style :background-color]))))) (elements selector)))))
(defn page-shows-no [selector]
  (g/should (empty? (elements selector))))

(defgiven "the page lists the sessions:" isaac.lido.page-steps/sessions)
(defgiven "the page holds a reply from {crew:string}:" isaac.lido.page-steps/reply)
(defgiven "the page has session {session:string} open with {crew:string}" isaac.lido.page-steps/open-page)
(defgiven "the page holds the messages:" isaac.lido.page-steps/messages)
(defwhen "the page renders the conversation" isaac.lido.page-steps/render-page)
(defwhen #"the page applies the action (\[.+\])" isaac.lido.page-steps/apply-page-action)
(defwhen #"the page applies the action (\[.+\]) with:" isaac.lido.page-steps/apply-page-action)
(defthen "the page shows:" isaac.lido.page-steps/page-shows)
(defthen "the page shows no {selector:string} element" isaac.lido.page-steps/page-shows-no)

(defgiven "the composer holds a draft of {lines:int} lines" isaac.lido.page-steps/draft-lines)
(defgiven "the composer holds the draft {text:string}" isaac.lido.page-steps/draft-text)
(defgiven "the reader is {distance:int} px from the bottom of the conversation" isaac.lido.page-steps/reader-distance)
(defgiven "the page has received the stream event:" isaac.lido.page-steps/stream-event)
(defwhen "the page renders the composer" isaac.lido.page-steps/render-page)
(defwhen "the page receives the stream event:" isaac.lido.page-steps/stream-event)
(defthen "the composer's textarea has {rows:int} rows" isaac.lido.page-steps/textarea-rows)
(defthen "the conversation is pinned to the bottom" isaac.lido.page-steps/pinned)
(defthen "the conversation is not pinned to the bottom" isaac.lido.page-steps/not-pinned)
