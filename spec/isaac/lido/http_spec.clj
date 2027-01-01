(ns isaac.lido.http-spec
  (:require [cheshire.core :as json]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [isaac.foundation.config.loader :as config]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.logger :as log]
            [isaac.agent.api :as agent]
            [isaac.agent.bridge.cancellation :as cancellation]
            [isaac.agent.session.store.spi :as store]
            [isaac.lido.http :as sut]
            [isaac.lido.sessions :as sessions]
            [isaac.lido.widgets :as widgets]
            [speclj.core :refer :all]))

(defn- body-text [response]
  (let [body (:body response)]
    (if (string? body) body (slurp body))))

(defn- content-type [response] (get-in response [:headers "Content-Type"]))

(defn- body-bytes [response]
  (with-open [in (io/input-stream (let [b (:body response)] (if (string? b) (.getBytes b "UTF-8") b)))
              out (java.io.ByteArrayOutputStream.)]
    (io/copy in out) (vec (.toByteArray out))))

(describe "Lido HTTP handlers"

  (it "names the page's version by every file of its own the page loads"
    (let [resource io/resource
          version  (fn [changed]
                     (with-redefs [io/resource (fn [path] (when-not (= changed path) (resource path)))]
                       (@#'sut/digest-page)))]
      (should= (version nil) @sut/page-version)
      (doseq [path ["isaac/lido/ui/app.cljs" "isaac/lido/ui/views.cljc" "isaac/lido/public/lido.css"]]
        (should-not= (version nil) (version path)))))

  (it "serves a public image byte for byte (2026-12-08: the favicon went out as text and broke)"
    (let [response (sut/public-handler {:route-params {:* "icons/isaac-64.png"}})
          expected (with-open [in (io/input-stream (io/resource "isaac/lido/public/icons/isaac-64.png"))
                               out (java.io.ByteArrayOutputStream.)]
                     (io/copy in out) (vec (.toByteArray out)))]
      (should= 200 (:status response))
      (should= "image/png" (content-type response))
      (should= expected (body-bytes response))))

  (context "page"

    (it "serves the page shell as HTML"
      (let [response (sut/page-handler {:uri "/lido"})]
        (should= 200 (:status response))
        (should-contain "text/html" (content-type response))
        (should-contain "<div id=\"app\"" (body-text response))))

    (it "loads Scittle, Replicant and Lido's namespaces in order"
      (let [html  (body-text (sut/page-handler {:uri "/lido"}))
            order (map #(str/index-of html %) ["vendor/scittle.js" "vendor/scittle.replicant.js"
                                               "/lido/ui/views.cljc" "/lido/ui/app.cljs"])]
        (should (every? some? order))
        (should= order (sort order)))))

  (context "host branding"
    (it "omits branding when the host sets none"
      (should= {"text" (json/parse-string (json/generate-string sut/DEFAULT-TEXT))}
               (json/parse-string (:body (sut/settings-handler {:config {}}))))
      (should= 404 (:status (sut/icon-handler {:config {}}))))

    (it "reports colors and serves an SVG icon beneath the Isaac root"
      (let [root "target/lido-branding-spec"
            icon (java.io.File. root "config/lantern.svg")]
        (.mkdirs (.getParentFile icon))
        (spit icon "<svg/>")
        (with-redefs [config/root (fn [] root) fs/instance (fn [] (fs/real-fs))]
          (let [config {:lido {:icon "config/lantern.svg" :colors {"accent" "#2f6f8f"}}}]
            (should= "/lido/icon" (get (json/parse-string (:body (sut/settings-handler {:config config}))) "icon"))
            (should= {"accent" "#2f6f8f"} (get (json/parse-string (:body (sut/settings-handler {:config config}))) "colors"))
            (should= "image/svg+xml" (content-type (sut/icon-handler {:config config})))
            (should= 404 (:status (sut/icon-handler {:config {:lido {:icon "config/missing.svg"}}})))))))

    (it "uses the image type from the configured icon extension"
      (let [root "target/lido-branding-spec"]
        (with-redefs [config/root (fn [] root) fs/instance (fn [] (fs/real-fs))]
          (doseq [[extension expected] [["png" "image/png"] ["ico" "image/x-icon"]
                                       ["jpg" "image/jpeg"] ["webp" "image/webp"]]]
            (let [icon (java.io.File. root (str "config/lantern." extension))]
              (.mkdirs (.getParentFile icon))
              (spit icon "image")
              (should= expected (content-type (sut/icon-handler {:config {:lido {:icon (str "config/lantern." extension)}}})))))))))

  (context "public files"

    (it "serves a vendored script with a JavaScript content type"
      (let [response (sut/public-handler {:route-params {:* "vendor/scittle.js"}})]
        (should= 200 (:status response))
        (should-contain "javascript" (content-type response))))

    (it "serves the stylesheet"
      (should-contain "text/css" (content-type (sut/public-handler {:route-params {:* "lido.css"}}))))

    (it "answers 404 for a file that isn't there"
      (should= 404 (:status (sut/public-handler {:route-params {:* "nope.js"}}))))

    (it "refuses paths that climb out of the public folder"
      (should= 404 (:status (sut/public-handler {:route-params {:* "../widgets/about.cljs"}})))
      (should= 404 (:status (sut/public-handler {:route-params {:* "/etc/passwd"}})))))

  (context "page namespaces"

    (it "serves a UI namespace as source for Scittle"
      (let [response (sut/ui-handler {:route-params {:* "views.cljc"}})]
        (should= 200 (:status response))
        (should-contain "(ns isaac.lido.ui.views" (body-text response))))

    (it "serves only .cljs and .cljc files"
      (should= 404 (:status (sut/ui-handler {:route-params {:* "views.clj"}}))))

    (it "refuses paths that climb out of the UI folder"
      (should= 404 (:status (sut/ui-handler {:route-params {:* "../http.clj"}})))))

  (context "widgets"

    (before (widgets/clear!))

    (it "lists installed widgets as JSON"
      (widgets/register-widget-entry! [:marigold/beacon {:title "Beacon" :script "isaac/lido/widgets/spec_fixture.cljs"}])
      (let [response (sut/widgets-handler {})]
        (should= 200 (:status response))
        (should-contain "application/json" (content-type response))
        (should= {"widgets" [{"id" "marigold/beacon" "title" "Beacon" "src" "/lido/widget/marigold/beacon"}]}
                 (json/parse-string (body-text response)))))

    (it "serves a registered widget's script"
      (widgets/register-widget-entry! [:marigold/beacon {:title "Beacon" :script "isaac/lido/widgets/spec_fixture.cljs"}])
      (let [response (sut/widget-script-handler {:route-params {:* "marigold/beacon"}})]
        (should= 200 (:status response))
        (should-contain "register!" (body-text response))))

    (it "answers 404 for a widget nobody registered"
      (should= 404 (:status (sut/widget-script-handler {:route-params {:* "marigold/ghost"}}))))))

(describe "Lido messages"
  (it "rejects an absent session and blank messages"
    (with-redefs [store/registered-store (fn [] :sessions)
                  store/get-session (fn [_ id] (when (= id "beacon") {:id id :crew "cordelia"}))]
      (should= 404 (:status (sut/message-handler {:route-params {:id "absent"} :body "{\"text\":\"Ahoy\"}"})))
      (should= 400 (:status (sut/message-handler {:route-params {:id "beacon"} :body "{\"text\":\"  \"}"})))))
  (it "dispatches a turn to Lido without waiting for the reply"
    (let [request (promise)]
      (with-redefs [store/registered-store (fn [] :sessions)
                    store/get-session (fn [_ id] {:id id :crew "cordelia"})
                    agent/dispatch! (fn [charge] (deliver request charge))
                    isaac.lido.sessions/remember-opened! (fn [_] nil)]
        (should= 202 (:status (sut/message-handler {:route-params {:id "beacon"} :body "{\"text\":\"Ahoy\"}"})))
        (should= "beacon" (:session-key (deref request 1000 nil)))
        (should= "Ahoy" (:input @request))
        (should= {:kind :lido} (:origin @request))
        (should= :queue (:mid-turn-input @request)))))
  (it "joins what waits, then this message, to the running turn when asked to"
    (let [calls (atom [])
          done  (promise)]
      (with-redefs [store/registered-store (fn [] :sessions)
                    store/get-session (fn [_ id] {:id id :crew "cordelia"})
                    isaac.agent.turn.queue/join-waiting! (fn [id] (swap! calls conj [:join id]) 2)
                    agent/dispatch! (fn [{:keys [input mid-turn-input]}] (swap! calls conj [input mid-turn-input]) (deliver done true))
                    isaac.lido.sessions/remember-opened! (fn [_] nil)]
        (should= 202 (:status (sut/message-handler {:route-params {:id "beacon"} :body "{\"text\":\"Ahoy\",\"join\":true}"})))
        (deref done 1000 nil)
        (should= [[:join "beacon"] ["Ahoy" :join]] @calls)
        (should= 400 (:status (sut/message-handler {:route-params {:id "beacon"} :body "{\"text\":\"Ahoy\",\"join\":\"yes\"}"}))))))
  (it "tells every open page about a message before its turn, naming the page and the sender, with no file path"
    (let [told (atom [])
          send (fn [running body principal]
                 (let [done (promise)]
                   (with-redefs [store/registered-store (fn [] :sessions)
                                 store/get-session (fn [_ id] {:id id :crew "cordelia"})
                                 sessions/busy? (fn [_ _] running)
                                 isaac.lido.http/attachment-file (fn [_ _] (io/file "target/lido-sent/0123456789ab-lamp.png"))
                                 isaac.agent.turn.queue/join-waiting! (fn [_] 0)
                                 isaac.lido.comm/publish! (fn [event] (swap! told conj event))
                                 agent/dispatch! (fn [_] (swap! told conj :dispatched) (deliver done true))
                                 sessions/remember-opened! (fn [_] nil)]
                     (sut/message-handler {:route-params {:id "beacon"} :body (json/generate-string body) :isaac/principal principal})
                     (deref done 1000 nil))))]
      (io/make-parents "target/lido-sent/x")
      (spit "target/lido-sent/0123456789ab.edn" (pr-str {:name "lamp.png" :media-type "image/png" :bytes 6}))
      (send false {:text "Ahoy" :page "deck" :attachments ["0123456789ab"]} {:name "ada" :display-name "Ada Lovelace" :via :session})
      (send true {:text "Again" :page "deck"} {:name "phone" :via :token})
      (send true {:text "Now" :join true :page {:not "a name"}} nil)
      (should= [:dispatched :dispatched :dispatched] (filterv keyword? (take-nth 2 (rest @told))))
      (let [[a b c] (map #(dissoc % :at) (take-nth 2 @told))]
        (should= {:type "sent" :session "beacon" :text "Ahoy" :page "deck" :sender "Ada Lovelace" :sender-id "ada"
                  :attachments [{:id "0123456789ab" :name "lamp.png" :media-type "image/png" :bytes 6}]} a)
        (should= {:type "sent" :session "beacon" :text "Again" :page "deck" :sender "phone" :sender-id "phone" :waits-for "turn"} b)
        (should= {:type "sent" :session "beacon" :text "Now" :waits-for "step"} c))))
  (it "tells no page about a message it refused"
    (let [told (atom [])]
      (with-redefs [store/registered-store (fn [] :sessions)
                    store/get-session (fn [_ id] {:id id :crew "cordelia"})
                    isaac.lido.comm/publish! (fn [event] (swap! told conj event))]
        (should= 400 (:status (sut/message-handler {:route-params {:id "beacon"} :body "{\"text\":\"  \"}"})))
        (should= [] @told))))
  (it "still sends when the other pages can't be told"
    (let [done (promise)]
      (with-redefs [store/registered-store (fn [] :sessions)
                    store/get-session (fn [_ id] {:id id :crew "cordelia"})
                    sessions/busy? (fn [_ _] (throw (ex-info "no claims" {})))
                    agent/dispatch! (fn [{:keys [input]}] (deliver done input))
                    sessions/remember-opened! (fn [_] nil)]
        (log/capture-logs
          (should= 202 (:status (sut/message-handler {:route-params {:id "beacon"} :body "{\"text\":\"Ahoy\"}"})))
          (should= "Ahoy" (deref done 1000 nil))))))
  (it "joins what waits without a new message"
    (with-redefs [store/registered-store (fn [] :sessions)
                  store/get-session (fn [_ id] (when (= id "beacon") {:id id}))
                  isaac.agent.turn.queue/join-waiting! (fn [_] 2)]
      (should= {:joined 2} (json/parse-string (:body (sut/join-handler {:route-params {:id "beacon"}})) true))
      (should= 404 (:status (sut/join-handler {:route-params {:id "absent"}})))))
  (it "logs which key or button sent a message, and never its text"
    (log/capture-logs
      (with-redefs [store/registered-store (fn [] :sessions)
                    store/get-session (fn [_ id] {:id id :crew "cordelia"})
                    isaac.agent.turn.queue/join-waiting! (fn [_] 0)
                    agent/dispatch! (fn [_])
                    isaac.lido.sessions/remember-opened! (fn [_] nil)]
        (doseq [body ["{\"text\":\"Ahoy\",\"sent-by\":\"enter\"}"
                      "{\"text\":\"Ahoy\",\"sent-by\":\"cmd-enter\",\"join\":true}"
                      "{\"text\":\"Ahoy\",\"sent-by\":\"made up\"}"
                      "{\"text\":\"Ahoy\"}"]]
          (should= 202 (:status (sut/message-handler {:route-params {:id "beacon"} :body body}))))
        (sut/join-handler {:route-params {:id "beacon"} :body "{\"sent-by\":\"button\"}"}))
      (let [entries (filter #(#{:lido/message-sent :lido/join-asked} (:event %)) @log/captured-logs)]
        (should= [[:lido/message-sent "beacon" "enter" false]
                  [:lido/message-sent "beacon" "cmd-enter" true]
                  [:lido/message-sent "beacon" nil false]
                  [:lido/message-sent "beacon" nil false]
                  [:lido/join-asked "beacon" "button" true]]
                 (mapv (juxt :event :session :sent-by :join) entries))
        (should-not (str/includes? (pr-str entries) "Ahoy"))))))

(describe "Lido session HTTP"
  (it "passes the query to the session search and records sent sessions"
    (let [calls (atom [])
          dispatched (promise)]
      (with-redefs [store/registered-store (fn [] :sessions)
                    store/get-session (fn [_ id] {:id id :crew "cordelia"})
                    isaac.lido.sessions/list-sessions (fn [_ q] (swap! calls conj q) [])
                    isaac.lido.sessions/remember-opened! (fn [id] (swap! calls conj id))
                    agent/dispatch! (fn [charge] (deliver dispatched charge))]
        (should= 200 (:status (sut/list-sessions-handler {:query-string "q=HARBOR"})))
        (should= ["HARBOR"] @calls)
        (should= 202 (:status (sut/message-handler {:route-params {:id "beacon"} :body "{\"text\":\"Ahoy\"}"})))
        (should= "Ahoy" (:input (deref dispatched 2000 nil)))
        (should= ["HARBOR" "beacon"] @calls))))

  (it "validates pagination query values and caps the requested limit at 200"
    (let [calls (atom [])]
      (with-redefs [store/registered-store (fn [] :sessions)
                    isaac.lido.sessions/open-session (fn [_ id options]
                                                       (swap! calls conj [id options]) {:id id :messages [] :before nil})]
        (doseq [query ["limit=0" "limit=hi" "limit=-1" "before=-1" "before=hi" "before=1.5"]]
          (should= 400 (:status (sut/open-session-handler {:route-params {:id "beacon"} :query-string query}))))
        (should= [] @calls)
        (should= 200 (:status (sut/open-session-handler {:route-params {:id "beacon"} :query-string "limit=900&before=2"})))
        (should= ["beacon" {:limit 200 :before 2}] (last @calls))
        (sut/open-session-handler {:route-params {:id "beacon"}})
        (should= ["beacon" {:limit 50}] (last @calls)))))

  (it "validates crew pagination and caps it at 200"
    (let [calls (atom [])]
      (with-redefs [store/registered-store (fn [] :sessions)
                    isaac.lido.sessions/crew-sessions (fn [_ crew limit]
                                                        (swap! calls conj [crew limit]) {:sessions [] :more false})]
        (doseq [query ["crew=cordelia&limit=0" "crew=cordelia&limit=hi" "crew=cordelia&limit=-1"]]
          (should= 400 (:status (sut/list-sessions-handler {:query-string query}))))
        (should= [] @calls)
        (sut/list-sessions-handler {:query-string "crew=cordelia"})
        (sut/list-sessions-handler {:query-string "crew=cordelia&limit=900"})
        (should= [["cordelia" 5] ["cordelia" 200]] @calls))))

  (it "trims a title and clears it with whitespace"
    (let [session (atom {:id "beacon" :crew "cordelia"})]
      (with-redefs [store/registered-store (fn [] :sessions)
                    store/get-session (fn [_ _] @session)
                    store/update-session! (fn [_ _ changes] (swap! session merge changes))
                    store/chronicle-transcript (fn [& _] [])]
        (let [response (sut/rename-session-handler {:route-params {:id "beacon"} :body "{\"title\":\" Beacon watch  \"}"})]
          (should= 200 (:status response))
          (should= "Beacon watch" (get (json/parse-string (:body response)) "label"))
          (should= "Beacon watch" (:title @session)))
        (let [response (sut/rename-session-handler {:route-params {:id "beacon"} :body "{\"title\":\"   \"}"})]
          (should= 200 (:status response))
          (should= "Session" (get (json/parse-string (:body response)) "label"))
          (should= nil (:title @session))))))

  (it "returns 404 for a missing session and 400 for a non-string title"
    (with-redefs [store/registered-store (fn [] :sessions)
                  store/get-session (fn [_ _] nil)]
      (should= 404 (:status (sut/rename-session-handler {:route-params {:id "missing"} :body "{\"title\":\"Hello\"}"})))
      (doseq [body ["{}" "{\"title\":null}" "{\"title\":4}" "{" "[]"]]
        (should= 400 (:status (sut/rename-session-handler {:route-params {:id "beacon"} :body body}))))))

  (it "rejects an unknown crew"
    (with-redefs [config/snapshot (fn [& _] {:crew {"cordelia" {}}})]
      (let [response (sut/create-session-handler {:body "{\"title\":\"Lost\",\"crew\":\"nobody\"}"})]
        (should= 400 (:status response))
        (should= {"error" "unknown crew: nobody"} (json/parse-string (:body response)))))))

(describe "slash commands HTTP"
  (it "lists the session crew's commands sorted by name and rejects unknown sessions"
    (with-redefs [store/registered-store (fn [] :sessions)
                  store/get-session (fn [_ id] (when (= id "beacon") {:id id :crew "cordelia"}))
                  isaac.agent.slash.registry/all-commands (fn [index ctx]
                    (should= "cordelia" (:crew ctx))
                    [{:name "status" :description "Show session status"}])]
      (should= {"commands" [{"name" "status" "description" "Show session status"}]}
               (json/parse-string (:body (sut/session-commands-handler {:route-params {:id "beacon"} :config {:module-index {}}}))))
      (should= 404 (:status (sut/session-commands-handler {:route-params {:id "missing"}})))))
  (it "lists commands for a new session's crew"
    (with-redefs [isaac.agent.slash.registry/all-commands (fn [_ ctx] [{:name (:crew ctx) :description "Crew"}])]
      (should= {"commands" [{"name" "cordelia" "description" "Crew"}]}
               (json/parse-string (:body (sut/commands-handler {:query-string "crew=cordelia" :config {:crew {"cordelia" {}}}})))))))

(describe "slash command dispatch"
  (it "publishes the bridge's answer as a named command and leaves ordinary turns alone"
    (let [slash (promise)
          ordinary (promise)]
      (with-redefs [store/registered-store (fn [] :sessions)
                    store/get-session (fn [_ id] {:id id :crew "cordelia"})
                    isaac.lido.sessions/remember-opened! (fn [_] nil)
                    agent/dispatch! (fn [charge]
                                      (deliver (get {"/model echo" slash "Hello" ordinary} (:input charge)) charge))]
        (sut/message-handler {:route-params {:id "beacon"} :body "{\"text\":\"/model echo\"}"})
        (sut/message-handler {:route-params {:id "beacon"} :body "{\"text\":\"Hello\"}"})
        (let [slash-charge (deref slash 2000 nil)
              ordinary-charge (deref ordinary 2000 nil)]
          (should= "/model echo" (:input slash-charge))
          (should= "Hello" (:input ordinary-charge))
          (should= "model" (isaac.lido.comm/command-name (:comm slash-charge)))
          (should= nil (isaac.lido.comm/command-name (:comm ordinary-charge))))))))

(describe "Lido sign-in doors"
  (it "advertises exactly the methods the host offers in their order"
    (let [config {:lido {:sign-in [:lantern :token]}
                  :http {:auth {:identity {:lantern {:issuer "https://accounts.google.com"
                                                    :audience [:google :client-id]}}}}
                  :google {:client-id "abc.apps.googleusercontent.com"}}]
      (should= {"methods" [{"type" "oidc" "id" "lantern" "issuer" "https://accounts.google.com"
                             "client-id" "abc.apps.googleusercontent.com"}
                            {"type" "token"}]}
               (json/parse-string (:body (sut/sign-in-handler {:config config}))))
      (should= {"methods" [{"type" "token"}]}
               (json/parse-string (:body (sut/sign-in-handler {:config {}}))))))

  (it "reports a verified OIDC person, using their principal id when the display name is absent"
    (should= {"id" "ada@harbor.test" "name" "ada@harbor.test" "email" "ada@harbor.test"
              "picture" nil "method" "lantern"}
             (json/parse-string (:body (sut/me-handler {:isaac/principal {:name "ada@harbor.test"
                                                                            :email "ada@harbor.test" :via :lantern}})))))

  (it "keeps unauthenticated development hosts working without an auth policy"
    (should= 200 (:status (sut/api-handler (fn [_] {:status 200}) {:config {}}))))

  (it "refuses API requests from a method not listed by Lido"
    (should= 403 (:status (sut/api-handler (fn [_] {:status 200}) {:uri "/lido/api/widgets" :request-method :get
                                            :isaac/principal {:via :lantern}
                                            :config {:lido {:sign-in [:token]}}}))))

  (it "attributes a message to the signed-in person"
    (let [charge (promise)]
      (with-redefs [store/registered-store (fn [] :sessions)
                    store/get-session (fn [_ id] {:id id :crew "cordelia"})
                    agent/dispatch! (fn [request] (deliver charge request))
                    sessions/remember-opened! (fn [_] nil)]
        (sut/message-handler {:route-params {:id "beacon"} :body "{\"text\":\"Ahoy\"}"
                              :isaac/principal {:name "ada@harbor.test" :email "ada@harbor.test"
                                                :display-name "Ada" :via :lantern}})
        (should= {:kind :handle :comm :lido :id "ada@harbor.test" :name "Ada" :email "ada@harbor.test" :authenticated true}
                 (:from (deref charge 1000 nil)))))))

(describe "Lido token turn attribution"
  (it "retains an HTTP identity for pasted-token callers"
    (let [charge (promise)]
      (with-redefs [store/registered-store (fn [] :sessions)
                    store/get-session (fn [_ id] {:id id :crew "cordelia"})
                    agent/dispatch! (fn [request] (deliver charge request))
                    sessions/remember-opened! (fn [_] nil)]
        (sut/message-handler {:route-params {:id "beacon"} :body "{\"text\":\"Ahoy\"}"
                              :isaac/principal {:name "phone" :via :token}})
        (should= {:kind :http :id "phone"}
                 (:from (deref charge 1000 nil)))))))

(describe "Lido attachments"
  (it "saves a binary upload and reads it back only in its own session"
    (let [root (.getCanonicalPath (io/file "target/lido-attachment-spec"))
          request {:route-params {:id "beacon"} :headers {"content-type" "image/png" "x-file-name" "lamp.png"}
                   :body (java.io.ByteArrayInputStream. (byte-array [0 1 -1]))}]
      (with-redefs [store/registered-store (fn [] :sessions)
                    store/get-session (fn [_ id] (when (#{"beacon" "other"} id) {:id id :crew "cordelia"}))
                    config/root (fn [] root)]
        (let [response (sut/upload-attachment-handler request)
              attachment (json/parse-string (:body response) true)
              name (str (:id attachment) "-" (:name attachment))]
          (should= 201 (:status response))
          (should= {:name "lamp.png" :media-type "image/png" :bytes 3} (dissoc attachment :id))
          (should= [0 1 -1] (body-bytes (sut/attachment-handler {:route-params {:id "beacon" :name name}})))
          (should= 404 (:status (sut/attachment-handler {:route-params {:id "other" :name name}})))
          (should= 404 (:status (sut/attachment-handler {:route-params {:id "beacon" :name "../session.edn"}})))))))

  (it "preserves an uploaded custom MIME type in dispatch and refuses unknown ids"
    (let [root (.getCanonicalPath (io/file "target/lido-custom-mime-spec"))
          dispatched (promise)]
      (with-redefs [store/registered-store (fn [] :sessions)
                    store/get-session (fn [_ id] {:id id :crew "cordelia"})
                    config/root (fn [] root)
                    agent/dispatch! (fn [charge] (deliver dispatched charge))
                    sessions/remember-opened! (fn [_] nil)]
        (let [response (sut/upload-attachment-handler
                         {:route-params {:id "beacon"} :headers {"x-file-name" "sketch.tiff"
                                                               "content-type" "image/tiff"}
                          :body (java.io.ByteArrayInputStream. (byte-array [1 2]))})
              id (:id (json/parse-string (:body response) true))]
          (should= 400 (:status (sut/message-handler {:route-params {:id "beacon"}
                                                      :body "{\"text\":\"Hello\",\"attachments\":[\"bogus\"]}"})))
          (should= 202 (:status (sut/message-handler
                                 {:route-params {:id "beacon"}
                                  :body (json/generate-string {:text "Inspect" :attachments [id]})})))
          (should= "image/tiff" (get-in (deref dispatched 1000 nil) [:attachments 0 :media-type]))))))

  (it "rejects unsafe names and files over 20 MB"
    (with-redefs [store/registered-store (fn [] :sessions)
                  store/get-session (fn [_ id] {:id id :crew "cordelia"})]
      (doseq [name ["../secrets" ".hidden" "a\\b"]]
        (should= 400 (:status (sut/upload-attachment-handler
                                {:route-params {:id "beacon"} :headers {"x-file-name" name}
                                 :body (java.io.ByteArrayInputStream. (byte-array [1]))}))))
      (should= 413 (:status (sut/upload-attachment-handler
                              {:route-params {:id "beacon"} :headers {"x-file-name" "large.bin" "content-length" "20971521"}})))))

  (it "dispatches an attachment-only message but refuses an id from another session"
    (let [root (.getCanonicalPath (io/file "target/lido-attachment-dispatch-spec"))
          dispatched (promise)]
      (with-redefs [store/registered-store (fn [] :sessions)
                    store/get-session (fn [_ id] (when (#{"beacon" "other"} id) {:id id :crew "cordelia"}))
                    config/root (fn [] root)
                    agent/dispatch! (fn [charge] (deliver dispatched charge))
                    sessions/remember-opened! (fn [_] nil)]
        (let [upload (sut/upload-attachment-handler {:route-params {:id "beacon"}
                                                      :headers {"x-file-name" "lamp.png" "content-type" "image/png"}
                                                      :body (java.io.ByteArrayInputStream. (byte-array [42]))})
              id (:id (json/parse-string (:body upload) true))
              body (json/generate-string {:text "" :attachments [id]})]
          (should= 400 (:status (sut/message-handler {:route-params {:id "other"} :body body})))
          (should= 202 (:status (sut/message-handler {:route-params {:id "beacon"} :body body})))
          (should= [{:path (str root "/sessions/cordelia/beacon/attachments/" id "-lamp.png")
                     :name "lamp.png" :media-type "image/png" :bytes 1}]
                   (:attachments (deref dispatched 1000 nil))))))))

(describe "Lido stopping a turn"
  (it "stamps the turn and interrupts it, only when one is running"
    (let [calls (atom [])
          running (atom true)
          stop! #(sut/cancel-handler {:route-params {:id "beacon"} :body "{}"})]
      (with-redefs [store/registered-store (fn [] :sessions)
                    store/get-session (fn [_ id] {:id id :crew "cordelia"})
                    store/running-turn? (fn [_ _] @running)
                    store/request-cancel! (fn [_ id] (swap! calls conj [:stamp id]) true)
                    cancellation/cancel! (fn [id] (swap! calls conj [:interrupt id]) true)]
        (let [response (stop!)]
          (should= 200 (:status response))
          (should= {"cancelled" true} (json/parse-string (:body response)))
          (should= [[:stamp "beacon"] [:interrupt "beacon"]] @calls))
        (reset! running false)
        (should= {"cancelled" false} (json/parse-string (:body (stop!))))
        (should= 2 (count @calls)))))

  (it "answers 404 for a session that does not exist"
    (with-redefs [store/registered-store (fn [] :sessions)
                  store/get-session (fn [_ _] nil)]
      (should= 404 (:status (sut/cancel-handler {:route-params {:id "missing"} :body "{}"}))))))
