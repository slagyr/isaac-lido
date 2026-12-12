(ns isaac.lido.helpers.attachments
  (:require [cheshire.core :as json]
            [clojure.java.io :as io]
            [gherclj.core :as g]
            [isaac.agent.api :as agent]
            [isaac.agent.session.store.spi :as store]
            [isaac.agent.session.store.memory :as memory]
            [isaac.foundation.config.loader :as config]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [isaac.lido.http :as http]
            [isaac.lido.sessions :as sessions]))

(defn- fixture []
  (or (g/get :attachment-fixture)
      (let [root (.getAbsolutePath (io/file "target/lido-attachment-features" (str (java.util.UUID/randomUUID))))
            fs* (fs/real-fs)
            sess (memory/create-store root)]
        (nexus/-with-nested-nexus {:fs fs* :root root}
          (store/open-session! sess "lido-beacon" {:crew "cordelia"})
          (store/open-session! sess "lido-other" {:crew "cordelia"}))
        (let [fixture {:root root :store sess}]
          (g/assoc! :attachment-fixture fixture)
          fixture))))

(defn- with-fixture [f]
  (let [{:keys [root store]} (fixture)
        session-store store]
    (nexus/-with-nested-nexus {:fs (fs/real-fs) :root root}
      (with-redefs [store/registered-store (fn [] session-store)
                    config/root (fn [] root)
                    sessions/remember-opened! (fn [_] nil)]

        (f)))))

(defn- upload! [name media bytes session]
  (with-fixture
    (fn []
      (let [response (http/upload-attachment-handler
                       {:route-params {:id session} :headers {"x-file-name" name "content-type" media}
                        :body (java.io.ByteArrayInputStream. bytes)})]
        (g/assoc! :attachment-response response)
        (when (= 201 (:status response))
          (g/assoc! :attachment-upload (json/parse-string (:body response) true))
          (g/assoc! :attachment-source (vec bytes)))))))

(defn upload-text! [name media content session]
  (upload! name media (.getBytes content "UTF-8") session))

(defn upload-sized! [name media count session]
  (upload! name media (byte-array count) session))

(defn status [expected]
  (g/should= expected (:status (g/get :attachment-response))))

(defn metadata [name media bytes]
  (g/should= {:name name :media-type media :bytes bytes}
             (select-keys (g/get :attachment-upload) [:name :media-type :bytes])))

(defn- filename []
  (let [{:keys [id name]} (g/get :attachment-upload)]
    (str id "-" name)))

(defn read-bytes [session]
  (let [response (with-fixture
                   #(http/attachment-handler {:route-params {:id session :name (filename)}}))]
    (g/should= 200 (:status response))
    (with-open [stream (:body response)]
      (g/should= (g/get :attachment-source) (vec (.readAllBytes stream))))))

(defn send! [text session]
  (let [result (promise)
        response (with-fixture
                   #(with-redefs [agent/dispatch! (fn [charge] (deliver result charge))]
                      (let [response (http/message-handler
                                       {:route-params {:id session} :config {}
                                        :body (json/generate-string
                                                {:text text :attachments [(:id (g/get :attachment-upload))]})})]
                        (when (= 202 (:status response))
                          (g/assoc! :attachment-dispatch (deref result 3000 nil)))
                        response)))]
    (g/assoc! :attachment-response response)))

(defn dispatched [session]
  (let [charge (g/get :attachment-dispatch)
        ref (first (:attachments charge))]
    (g/should= session (:session-key charge))
    (g/should= (:name (g/get :attachment-upload)) (:name ref))
    (g/should= (str (-> (fixture) :root) "/sessions/cordelia/" session "/attachments/" (filename))
               (:path ref))))

(defn seed-user-message! [text session]
  (let [{:keys [root store]} (fixture)
        {:keys [name media-type bytes]} (g/get :attachment-upload)]
    (nexus/-with-nested-nexus {:fs (fs/real-fs) :root root}
      (store/append-message! store session {:role "user" :content text
                                             :attachments [{:path (str root "/sessions/cordelia/" session "/attachments/" (filename))
                                                            :name name :media-type media-type :bytes bytes}]}))))

(defn open! [session]
  (with-fixture
    #(g/assoc! :attachment-history
               (sessions/open-session (store/registered-store) session))))

(defn history [name]
  (g/should= name (get-in (g/get :attachment-history) [:messages 0 :attachments 0 :name]))
  (g/should= (:id (g/get :attachment-upload))
             (get-in (g/get :attachment-history) [:messages 0 :attachments 0 :id])))
