(ns isaac.lido.ui.app-spec
  "Browser-only specs: real DOM rendering, real events, and widget scripts
   loaded over HTTP and evaluated by Scittle. The harness loads the fixture
   widgets before any spec runs and records what registered."
  (:require [clojure.string :as str]
            [isaac.lido.browser-harness :as harness]
            [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.app :as sut]
            [isaac.lido.ui.markdown :as markdown]
            [isaac.lido.ui.timestamps :as timestamps]
            [isaac.lido.ui.widgets :as widgets]
            [replicant.dom :as r]
            [speclj.core :refer [describe context it before should= should-contain should should-not]]))

(defn- mounted []
  (let [el (js/document.createElement "div")]
    (r/set-dispatch! sut/dispatch!)
    (sut/render! el @sut/store)
    el))

(defn- text-of [el selector] (some-> (.querySelector el selector) .-textContent))

(defn- immediate-response [value]
  (let [current (atom value)
        chain #js {}]
    (aset chain "then" (fn [callback]
                          (reset! current (callback @current))
                          chain))
    (aset chain "catch" (fn [_] chain))
    chain))

(describe "Lido page in the browser"

  (before (.replaceState js/history nil "" "/lido")
          (reset! sut/store (assoc actions/initial-state :token "phone-secret"))
          (widgets/clear!))

  (it "renders only Google when token sign-in is not allowed"
    (reset! sut/store (assoc actions/initial-state :token nil :sign-in-methods
                             [{:type "oidc" :id "google" :issuer "https://accounts.google.com"
                               :client-id "google.apps.googleusercontent.com"}]))
    (let [el (mounted)]
      (should= nil (.querySelector el ".sign-in input"))
      (should= "Sign in with Google" (text-of el ".sign-in-with"))))

  (it "opens linked sessions in place, but leaves modified clicks to the browser"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :crews ["cordelia"]
                             :open-crew "cordelia" :crew-sessions {"cordelia" {:sessions [{:id "beacon" :label "Beacon"}]}}))
    (let [el (js/document.createElement "div")]
      (sut/mount-transcript! el)
      (let [link (.querySelector el ".crew-sessions a")
            modified (js/MouseEvent. "click" #js {:bubbles true :cancelable true :metaKey true})
            left-to-browser (atom nil)]
        ;; Record what Lido did, then cancel it ourselves: a link click the page
        ;; leaves alone really navigates, which would take the spec page away.
        (.addEventListener el "click" (fn [e] (reset! left-to-browser (not (.-defaultPrevented e))) (.preventDefault e)))
        (.dispatchEvent link modified)
        (should= true @left-to-browser)
        (should= nil (:current @sut/store))
        (let [plain (js/MouseEvent. "click" #js {:bubbles true :cancelable true})]
          (.dispatchEvent link plain)
          (should= true (.-defaultPrevented plain))
          (should= "beacon" (:current @sut/store))
          (should= "/lido/sessions/beacon" (.-pathname js/location))))))

  (it "Back and Forward restore the selected session"
    (sut/dispatch! {} [[:session/open "beacon"]])
    (sut/dispatch! {} [[:session/open "harbor"]])
    (should= "/lido/sessions/harbor" (.-pathname js/location))
    (.replaceState js/history nil "" "/lido/sessions/beacon")
    (.dispatchEvent js/window (js/Event. "popstate"))
    (should= "beacon" (:current @sut/store)))

  (it "mounting at a session URL restores that session"
    (.replaceState js/history nil "" "/lido/sessions/lido-beacon")
    (sut/mount! (js/document.createElement "div"))
    (should= "lido-beacon" (:current @sut/store)))

  (it "reads the browser's IANA time zone when mounting"
    (let [el (js/document.createElement "div")]
      (sut/mount! el)
      (should= (.. (js/Intl.DateTimeFormat.) (resolvedOptions) -timeZone) (:time-zone @sut/store))))

  (it "changes Today to Yesterday at midnight without a reload"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"
                             :time-zone "America/Denver" :now 1796679000000
                             :messages [{:role :assistant :text "Beacon" :model "sprint" :at "2026-12-07T19:58:00Z"}]))
    (let [el (js/document.createElement "div")]
      (sut/mount-transcript! el)
      (should= "12:58 PM · sprint" (text-of el ".reply-meta"))
      (swap! sut/store actions/apply-action [:time/tick] {:value 1796742000000})
      (should= "Yesterday 12:58 PM · sprint" (text-of el ".reply-meta"))))

  (it "formats the same instant in the browser and JVM conventions"
    (should= "12:58 PM" (timestamps/time-label "2026-12-07T19:58:00Z" "America/Denver"))
    (should= "Dec 7" (timestamps/day-text "2026-12-07T19:58:00Z" 1797500000000 "America/Denver")))

  (it "keeps the first crew close to the header and the first session close to New session"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :crews ["cordelia"]
                             :open-crew "cordelia" :host-crew "cordelia"
                             :crew-sessions {"cordelia" {:sessions [{:id "beacon" :label "Beacon"}]}}))
    (let [el (mounted)
          head (.querySelector el ".sessions-head")
          crew (.querySelector el ".crew-head")
          button (.querySelector el ".crew-new")
          session (.querySelector el ".crew-sessions li")]
      (.appendChild (.-body js/document) el)
      (try
        (should= true (<= (- (.. crew getBoundingClientRect -top) (.. head getBoundingClientRect -bottom)) 12))
        (should= true (<= (- (.. session getBoundingClientRect -top) (.. button getBoundingClientRect -bottom)) 12))
        (finally (.remove el)))))

  (it "opens one crew at a time, pages it, and starts a session with its crew"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :crews ["cordelia" "atticus"]
                             :host-crew "cordelia"))
    (let [el (js/document.createElement "div")]
      (sut/mount-transcript! el)
      (.click (.querySelector el ".crew-head"))
      (should= "cordelia" (:open-crew @sut/store))
      (swap! sut/store actions/apply-action [:crew-sessions/loaded]
             {:value {:crew "cordelia" :sessions [{:id "lido-beacon" :label "Beacon"}] :more true :limit 5}})
      (should= "Beacon" (text-of el ".crew-sessions .session-title"))
      (.click (.querySelector el ".show-more"))
      (should= "cordelia" (:open-crew @sut/store))
      (.click (.querySelector el ".crew:nth-child(2) .crew-head"))
      (should= "atticus" (:open-crew @sut/store))
      (should= nil (.querySelector el ".show-more"))
      (.click (.querySelector el ".crew-new"))
      (should= "atticus" (:new-crew @sut/store))
      (should= nil (:current @sut/store))))

  (it "opens the active session's crew when the session loads"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :crews ["cordelia" "atticus"]
                             :current "lido-beacon"))
    (swap! sut/store actions/apply-action [:session/loaded]
           {:value {:id "lido-beacon" :crew "cordelia" :messages []}})
    (should= "cordelia" (:open-crew @sut/store)))

  (it "grows for a pasted draft, caps its height and shrinks after send"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"))
    (let [el (js/document.createElement "div")]
      (.appendChild (.-body js/document) el)
      (sut/mount-transcript! el)
      (let [input (.querySelector el ".composer textarea")]
        (set! (.-value input) (str/join "\n" (repeat 30 "Beacon")))
        (.dispatchEvent input (js/Event. "input" #js {:bubbles true}))
        (should= 12 (.-rows (.querySelector el ".composer textarea")))
        (should= "auto" (.. (.querySelector el ".composer textarea") -style -overflowY))
        (sut/dispatch! {} [[:message/send]])
        (should= 1 (.-rows (.querySelector el ".composer textarea"))))
      (.remove el)))

  (it "follows streaming only at the bottom and offers a way back when reading"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"
                             :messages (vec (repeat 50 {:role :assistant :text "Beacon lit. The horizon is clear."}))))
    (let [el (js/document.createElement "div")]
      (set! (.. el -style -height) "300px")
      (set! (.. el -style -width) "800px")
      (set! (.. el -style -display) "grid")
      (.appendChild (.-body js/document) el)
      (sut/mount-transcript! el)
      (set! (.. (.querySelector el ".conversation") -style -height) "300px")
      (set! (.. (.querySelector el ".conversation") -style -display) "block")
      (set! (.. (.querySelector el ".conversation") -style -width) "500px")
      (let [transcript (.querySelector el ".transcript")]
        (set! (.. transcript -style -height) "180px")
        (set! (.. transcript -style -overflowY) "auto")
        (set! (.. transcript -style -maxHeight) "180px")
        (set! (.. transcript -style -flex) "none")
        (set! (.-scrollTop transcript) (.-scrollHeight transcript))
        (sut/stream-event! {:type "reply" :session "lido-beacon" :text "Still lit."})
        (should= (- (.-scrollHeight transcript) (.-clientHeight transcript)) (.-scrollTop transcript))
        (set! (.-scrollTop transcript) 0)
        (.dispatchEvent transcript (js/Event. "scroll" #js {:bubbles false}))
        (sut/stream-event! {:type "reply" :session "lido-beacon" :text "Another update."})
        (should= 0 (.-scrollTop transcript))
        (should= false (:transcript/pinned? @sut/store))
        (should= true (:transcript/new-messages? @sut/store))
        (should= "↓ New messages" (text-of el ".new-messages"))
        (.dispatchEvent (.querySelector el ".new-messages") (js/Event. "click" #js {:bubbles true}))
        (should= (- (.-scrollHeight (.querySelector el ".transcript")) (.-clientHeight (.querySelector el ".transcript"))) (.-scrollTop (.querySelector el ".transcript")))
        (should= nil (.querySelector el ".new-messages")))
      (.remove el)))

  (it "a one-pixel wheel up stops following while streaming and scrolling down resumes it"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"
                             :messages (vec (repeat 50 {:role :assistant :text "Beacon lit. The horizon is clear."}))))
    (let [el (js/document.createElement "div")]
      (set! (.. el -style -height) "300px")
      (.appendChild (.-body js/document) el)
      (sut/mount-transcript! el)
      (let [transcript (.querySelector el ".transcript")]
        (set! (.. transcript -style -height) "180px")
        (set! (.. transcript -style -overflowY) "auto")
        (set! (.-scrollTop transcript) (.-scrollHeight transcript))
        (.dispatchEvent transcript (js/WheelEvent. "wheel" #js {:deltaY -1 :bubbles true}))
        (set! (.-scrollTop transcript) (dec (.-scrollTop transcript)))
        (.dispatchEvent transcript (js/Event. "scroll"))
        (let [reading-position (.-scrollTop transcript)]
          (should= false (:transcript/pinned? @sut/store))
          (sut/stream-event! {:type "reply" :session "lido-beacon" :text "Still lit."})
          (should= reading-position (.-scrollTop transcript)))
        (should= "↓ New messages" (text-of el ".new-messages"))
        (.dispatchEvent transcript (js/WheelEvent. "wheel" #js {:deltaY 200 :bubbles true}))
        (set! (.-scrollTop transcript) (.-scrollHeight transcript))
        (.dispatchEvent transcript (js/Event. "scroll"))
        (should= true (:transcript/pinned? @sut/store)))
      (.remove el)))

  (it "a programmatic scroll event cannot undo a reader's scroll-up intent"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"
                             :messages (vec (repeat 50 {:role :assistant :text "Beacon lit. The horizon is clear."}))))
    (let [el (js/document.createElement "div")]
      (.appendChild (.-body js/document) el)
      (sut/mount-transcript! el)
      (let [transcript (.querySelector el ".transcript")]
        (set! (.. transcript -style -height) "180px")
        (set! (.. transcript -style -overflowY) "auto")
        (sut/render! el @sut/store)
        (.dispatchEvent transcript (js/Event. "scroll"))
        (should= true (:transcript/pinned? @sut/store))
        (.dispatchEvent transcript (js/WheelEvent. "wheel" #js {:deltaY -1 :bubbles true}))
        (.dispatchEvent transcript (js/Event. "scroll"))
        (should= false (:transcript/pinned? @sut/store)))
      (.remove el)))

  (it "touch dragging down and scrolling keys stop following immediately"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"))
    (let [el (js/document.createElement "div")]
      (.appendChild (.-body js/document) el)
      (sut/mount-transcript! el)
      (let [transcript (.querySelector el ".transcript")
            touch (fn [y] (js/Touch. #js {:identifier 1 :target transcript :clientY y}))]
        (.dispatchEvent transcript (js/TouchEvent. "touchstart" #js {:touches #js [(touch 100)] :bubbles true}))
        (.dispatchEvent transcript (js/TouchEvent. "touchmove" #js {:touches #js [(touch 101)] :bubbles true}))
        (should= false (:transcript/pinned? @sut/store))
        (doseq [key ["PageUp" "ArrowUp" "Home"]]
          (swap! sut/store assoc :transcript/pinned? true)
          (.dispatchEvent transcript (js/KeyboardEvent. "keydown" #js {:key key :bubbles true}))
          (should= false (:transcript/pinned? @sut/store))))
      (.remove el)))

  (it "opens a conversation at the bottom"
    (should= true @harness/opened-bottom))

  (it "a reload at a split URL loads every pane's session"
    (let [opened (atom [])]
      (with-redefs [sut/open-session! (fn [_ id] (swap! opened conj id))]
        (reset! sut/store (assoc actions/initial-state :token "phone-secret"))
        (sut/dispatch! {} [[:route/changed "/lido/sessions/harbor?panes=lido-beacon,harbor&layout=2"]]))
      (should= #{"lido-beacon" "harbor"} (set @opened))))

  (it "dragging the sidebar's edge resizes it and remembers the width"
    (.removeItem js/localStorage "isaac.lido/sidebar-width")
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :sidebar-width 260))
    (let [el (js/document.createElement "div")]
      (.appendChild (.-body js/document) el)
      (sut/mount-transcript! el)
      (let [handle (.querySelector el ".sidebar-resizer")
            start 260]
        (.dispatchEvent handle (js/PointerEvent. "pointerdown" #js {:bubbles true :clientX 240 :button 0}))
        (.dispatchEvent js/window (js/PointerEvent. "pointermove" #js {:clientX 300}))
        (.dispatchEvent js/window (js/PointerEvent. "pointerup" #js {:clientX 300}))
        (should= (js/Math.round (+ start 60)) (:sidebar-width @sut/store))
        (should= (str (js/Math.round (+ start 60))) (.getItem js/localStorage "isaac.lido/sidebar-width")))
      (.remove el)))

  (it "the appearance setting sets the page's theme and is remembered"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret"))
    (let [el (js/document.createElement "div")
          root (.-documentElement js/document)]
      (sut/mount-transcript! el)
      (sut/dispatch! {} [[:settings/theme "dark"]])
      (should= "dark" (.getAttribute root "data-theme"))
      (should-contain "dark" (.-cookie js/document))
      (sut/dispatch! {} [[:settings/theme "system"]])
      (should= nil (.getAttribute root "data-theme"))))

  (it "loads earlier messages near the top without jumping"
    (should= "before=30" @harness/history-query)
    (should= "Older beacon report" (get-in @harness/history-state [:messages 0 :text]))
    (should= nil (:session/before @harness/history-state))
    ;; within a pixel: restoring scrollTop rounds to device pixels (Linux lands 1px off)
    (should= true (or (<= (js/Math.abs (- @harness/history-offset @harness/history-restored-offset)) 1)
                      [@harness/history-offset @harness/history-restored-offset]))
    (should= "Start of the session" @harness/history-start-label))

  (it "holds the sign-in methods the server lists, as fetched by the page itself (isaac-eijc)"
    (should= [{:type "token"}
              {:type "oidc" :id "lantern-staff" :issuer "https://accounts.lantern.test" :client-id "harbor-client"}]
             @harness/fetched-sign-in-methods))

  (it "shows sign-in when no token is stored"
    (reset! sut/store actions/initial-state)
    (should= "Sign in" (text-of (mounted) ".sign-in button")))

  (it "signs in and persists the token"
    (.removeItem js/localStorage "isaac.lido/token")
    (let [el (js/document.createElement "div")]
      (sut/mount! el)
      (let [input (.querySelector el ".sign-in input")]
        (set! (.-value input) "phone-secret")
        (.dispatchEvent input (js/Event. "input" #js {:bubbles true}))
        (.dispatchEvent (.querySelector el ".sign-in form") (js/Event. "submit" #js {:bubbles true :cancelable true})))
      (should= "phone-secret" (.getItem js/localStorage "isaac.lido/token"))
      (should (.querySelector el ".sessions"))))

  (it "sends a bearer token for the widget list"
    (should= "Bearer phone-secret" @harness/widget-authorization))

  (it "rejects a refused token and returns to sign-in"
    (should= "That token was refused." (:auth-message @harness/rejected-state))
    (sut/dispatch! {} [[:auth/rejected]])
    (should= nil (:token @sut/store))
    (should= "That token was refused." (:auth-message @sut/store))
    (should= nil (.getItem js/localStorage "isaac.lido/token")))

  (it "a refused event stream forgets the signed-in credential without retrying"
    (doseq [status [401 403]]
      (let [el (js/document.createElement "div")
            response #js {:ok false :status status}
            chain (immediate-response response)]
        (reset! sut/store (assoc actions/initial-state :token "expired" :me {:method "google"}))
        (.setItem js/localStorage sut/TOKEN-KEY "expired")
        (reset! sut/stream-retry nil)
        (with-redefs [sut/stream-request (fn [_ _] chain)]
          (sut/mount-transcript! el)
          (sut/connect-stream! "expired" 1000)
          (should= nil (:token @sut/store))
          (should= "Your sign-in has expired. Sign in again." (:auth-message @sut/store))
          (should= nil (.getItem js/localStorage sut/TOKEN-KEY))
          (should= nil @sut/stream-retry)))))

  (it "a reloaded Google sign-in initializes renewal and stores its new credential"
    (let [old-google (.-google js/window)
          initialized (atom nil)
          token (str "header." (js/btoa (js/JSON.stringify #js {:iss "https://accounts.google.com" :exp (+ 3600 (js/Math.floor (/ (.now js/Date) 1000)))})) ".signature")
          credential (str "header." (js/btoa (js/JSON.stringify #js {:exp (+ 7200 (js/Math.floor (/ (.now js/Date) 1000)))})) ".signature")]
      (try
        (aset js/window "google" #js {:accounts #js {:id #js {:initialize #(reset! initialized %)}}})
        (.setItem js/localStorage sut/TOKEN-KEY token)
        (with-redefs [sut/load-google-script! (fn [] (immediate-response true))]
          (sut/mount! (js/document.createElement "div"))
          (sut/dispatch! {} [[:sign-in/methods [{:type "oidc" :issuer "https://accounts.google.com"
                                                 :client-id "google-client"}]]])
          (should= "google-client" (.-client_id @initialized))
          (should @sut/google-refresh-timer)
          ((.-callback @initialized) #js {:credential credential})
          (should= credential (:token @sut/store))
          (should= credential (.getItem js/localStorage sut/TOKEN-KEY)))
        (finally
          (when @sut/google-refresh-timer (js/clearTimeout @sut/google-refresh-timer))
          (reset! sut/google-refresh-timer nil)
          (aset js/window "google" old-google)
          (.removeItem js/localStorage sut/TOKEN-KEY)))))

  (it "renders the session list, conversation and composer into the DOM"
    (let [el (mounted)]
      (should= "Isaac" (text-of el ".sessions .site-title"))
      (should (.querySelector el ".composer textarea"))
      (should= nil (.querySelector el ".composer button[type=submit]:not(.phone-send)"))
      (should= nil (.querySelector el ".widgets"))))

  (it "typing in the composer updates the draft through dispatch"
    (let [el       (mounted)
          textarea (.querySelector el ".composer textarea")]
      (set! (.-value textarea) "Ahoy, Cordelia")
      (.dispatchEvent textarea (js/Event. "input" #js {:bubbles true}))
      (should= "Ahoy, Cordelia" (:draft @sut/store))))

  (it "renders registered widgets in the widget panel"
    (widgets/register! :marigold/beacon {:title "Beacon" :render (fn [_] [:p "Lit"])})
    (let [el (mounted)]
      (should= "Beacon" (text-of el ".widgets h3"))
      (should= "Lit" (text-of el ".widgets p"))))

  (context "loading widgets from the server"

    (it "evaluates each listed widget script, which registers itself"
      (should= [:marigold/beacon] @harness/loaded-widget-ids))

    (it "skips a widget whose script fails to load and keeps going"
      (should-contain "Lido widget marigold/ghost failed to load: HTTP 404" (harness/console-output))))  (it "renders the session list loaded from the API"
    (should= "Beacon" (get-in @harness/loaded-state [:sessions 0 :title]))
    (should-contain "Beacon" @harness/loaded-dom))

  (it "choosing a session shows its conversation"
    (should= "Is the beacon lit?" (get-in @harness/opened-state [:messages 0 :text]))
    (should-contain "Is the beacon lit?" @harness/opened-dom))

  (it "renders the saved ack in a reopened session with the crew's italic line"
    (should= "On it." (get-in @harness/opened-state [:messages 1 :text]))
    (should-contain "message ack" @harness/opened-dom)
    (should-contain "<em>On it.</em>" @harness/opened-dom))

  (it "shows a live ack once after reopening from the saved conversation"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"
                             :session-crew "cordelia" :busy? true))
    (sut/stream-event! {:type "bulletin" :session "lido-beacon" :kind "dispatch/ack" :text "On it."})
    (should= 1 (.-length (.querySelectorAll (mounted) ".message.ack")))
    (swap! sut/store actions/apply-action [:session/open "lido-beacon"] {})
    (swap! sut/store actions/apply-action [:session/loaded]
           {:value {:crew "cordelia" :messages [{:role "user" :text "Check the beacon"}
                                                  {:role "ack" :text "On it."}]}})
    (let [el (mounted)]
      (should= 1 (.-length (.querySelectorAll el ".message.ack")))
      (should= "On it." (text-of el ".message.ack em"))))

  (it "shows the working indicator after reopening mid-turn and clears it at turn end"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret"))
    (swap! sut/store actions/apply-action [:session/open "lido-beacon"] {})
    (swap! sut/store actions/apply-action [:session/loaded]
           {:value {:crew "cordelia" :messages [] :busy true}})
    (should= "Cordelia is working" (text-of (mounted) ".thinking .status-crew"))
    (sut/stream-event! {:type "turn-end" :session "lido-beacon"})
    (should= nil (text-of (mounted) ".thinking .status-crew")))

  (it "sends the user's message and displays live chatter, a tool, and the settled reply"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon" :draft "Ahoy"))
    (sut/dispatch! {} [[:message/send]])
    (should= "Ahoy" (get-in @sut/store [:messages 0 :text]))
    (should= true (:busy? @sut/store))
    (sut/stream-event! {:type "chatter" :session "lido-beacon" :text "Lit "})
    (sut/stream-event! {:type "chatter" :session "lido-beacon" :text "bright"})
    (should= "Lit bright" (get-in @sut/store [:messages 1 :text]))
    (sut/stream-event! {:type "tool-call" :session "lido-beacon" :tool "fs__grep"})
    (should= "▸ 1 tool: fs__grep" (text-of (mounted) ".tool-run"))
    (sut/stream-event! {:type "reply" :session "lido-beacon" :text "All lit"})
    (should= "All lit" (get-in @sut/store [:messages 3 :text]))
    (sut/stream-event! {:type "turn-end" :session "lido-beacon"})
    (should= false (:busy? @sut/store)))

  (it "clicking the label edits it, Enter saves to the sidebar, Escape cancels and blur saves"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"
                             :session-label "Beacon" :session-title "Beacon"
                             :session-crew "cordelia" :crews ["cordelia"] :open-crew "cordelia"
                             :crew-sessions {"cordelia" {:sessions [{:id "lido-beacon" :label "Beacon" :title "Beacon" :crew "cordelia"}]}}))
    (let [el (js/document.createElement "div")]
      (sut/mount-transcript! el)
      (.click (.querySelector el ".session-label"))
      (should= "Beacon" (.-value (.querySelector el "input.session-label")))
      (let [input (.querySelector el "input.session-label")]
        (set! (.-value input) "New beacon")
        (.dispatchEvent input (js/Event. "input" #js {:bubbles true}))
        (.dispatchEvent input (js/KeyboardEvent. "keydown" #js {:key "Escape" :bubbles true})))
      (should= "Beacon" (text-of el "span.session-label"))
      (should= "Beacon" (text-of el ".sessions .session-title"))
      (.click (.querySelector el ".session-label"))
      (let [input (.querySelector el "input.session-label")]
        (set! (.-value input) "Beacon watch")
        (.dispatchEvent input (js/Event. "input" #js {:bubbles true}))
        (.dispatchEvent input (js/KeyboardEvent. "keydown" #js {:key "Enter" :bubbles true})))
      (should= "Beacon watch" (text-of el "span.session-label"))
      (should= "Beacon watch" (text-of el ".sessions .session-title"))
      (.click (.querySelector el ".session-label"))
      (let [input (.querySelector el "input.session-label")]
        (set! (.-value input) "After blur")
        (.dispatchEvent input (js/Event. "input" #js {:bubbles true}))
        (.dispatchEvent input (js/Event. "blur" #js {:bubbles false})))
      (should= "After blur" (text-of el "span.session-label"))
      (should= "After blur" (text-of el ".sessions .session-title"))))

  (it "a space typed in the title editor is a space, not a key the editor swallows"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"
                             :session-label "Beacon" :session-title "Beacon" :session-crew "cordelia"))
    (let [el (js/document.createElement "div")]
      (sut/mount-transcript! el)
      (.click (.querySelector el ".session-label"))
      (let [input (.querySelector el "input.session-label")
            space (js/KeyboardEvent. "keydown" #js {:key " " :bubbles true :cancelable true})]
        (.dispatchEvent input space)
        (should= false (.-defaultPrevented space))
        (should= true (:title-editing? @sut/store)))))

  (it "shows the crew's italic ack once, in the conversation, while the working line still says the crew is working"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"
                             :session-crew "cordelia" :busy? true))
    (sut/stream-event! {:type "bulletin" :session "lido-beacon" :kind "dispatch/ack" :text "On it."})
    (let [el (mounted)
          ack (.querySelector el ".message.ack")]
      (should= "On it." (text-of el ".message.ack em"))
      (should= "C" (text-of el ".message.ack .avatar"))
      (should= "var(--crew-5)" (.. ack -style -color))
      (should= 1 (.-length (.querySelectorAll el ".message.ack")))
      (should= "Cordelia is working" (text-of el ".thinking .status-crew"))
      (should-not (re-find #"On it" (text-of el ".thinking")))
      (should (.querySelector el ".thinking .dots")))
    (sut/stream-event! {:type "reply" :session "lido-beacon" :text "Done."})
    (should= "On it." (text-of (mounted) ".message.ack em")))

  (it "shows a muted compaction note without displaying success"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"))
    (sut/stream-event! {:type "bulletin" :session "lido-beacon" :kind "compaction/start"})
    (sut/stream-event! {:type "bulletin" :session "lido-beacon" :kind "compaction/success"})
    (should= "Tidying up my notes…" (text-of (mounted) ".message.note")))

  (it "Return sends, Shift+Return preserves a newline, and Up recalls a sent message"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"))
    (let [el (mounted)
          input (.querySelector el ".composer textarea")]
      (set! (.-value input) "Ahoy")
      (.dispatchEvent input (js/Event. "input" #js {:bubbles true}))
      (.dispatchEvent input (js/KeyboardEvent. "keydown" #js {:key "Enter" :shiftKey true :bubbles true :cancelable true}))
      (should= "Ahoy" (:draft @sut/store))
      (.dispatchEvent input (js/KeyboardEvent. "keydown" #js {:key "Enter" :bubbles true :cancelable true}))
      (should= "" (:draft @sut/store))
      (.dispatchEvent input (js/KeyboardEvent. "keydown" #js {:key "ArrowUp" :bubbles true :cancelable true}))
      (should= "Ahoy" (:draft @sut/store))))

  (it "loads defaults when no cookie or legacy settings exist"
    (set! (.-cookie js/document) "lido_settings=; Path=/lido; Max-Age=0")
    (.removeItem js/localStorage sut/CREW-KEY)
    (sut/mount! (js/document.createElement "div"))
    (should= nil (:tool-display @sut/store))
    (should= (:host-crew @sut/store) (:new-crew @sut/store)))

  (it "migrates the legacy crew choice to the cookie and removes its key"
    (set! (.-cookie js/document) "lido_settings=; Path=/lido; Max-Age=0")
    (.setItem js/localStorage sut/CREW-KEY "atticus")
    (sut/mount! (js/document.createElement "div"))
    (should= "atticus" (:new-crew @sut/store))
    (should= nil (:tool-display @sut/store))
    (should= nil (.getItem js/localStorage sut/CREW-KEY))
    (should-contain "lido_settings=" (.-cookie js/document))
    (should-not (re-find #"tool-display" (js/decodeURIComponent (.-cookie js/document)))))

  (it "opens and closes the account menu with click, Escape and an outside click"
    (let [el (js/document.createElement "div")]
      (.appendChild (.-body js/document) el)
      (sut/mount-transcript! el)
      (let [button (.querySelector el ".account-button")]
        (.click button)
        (should= "Settings" (text-of el ".user-menu-item"))
        (.click button)
        (should= nil (.querySelector el ".user-menu"))
        (.click button)
        (.dispatchEvent js/document (js/KeyboardEvent. "keydown" #js {:key "Escape" :bubbles true}))
        (should= nil (.querySelector el ".user-menu"))
        (.click button)
        (.click (.querySelector el ".sessions"))
        (should= nil (.querySelector el ".user-menu")))
      (.remove el)))

  (it "closes the layout menu on Escape and on a click outside it, but not inside it"
    (let [el (js/document.createElement "div")]
      (.appendChild (.-body js/document) el)
      (sut/mount-transcript! el)
      (let [button (.querySelector el ".layout-button")]
        (should= "Sessions on screen" (.getAttribute button "title"))
        (.click button)
        (.click (.querySelector el ".layout-heading"))
        (should (.querySelector el ".layout-popover"))
        (.click (.querySelector el ".crew-list"))
        (should= nil (.querySelector el ".layout-popover"))
        (.click button)
        (.dispatchEvent js/document (js/KeyboardEvent. "keydown" #js {:key "Escape" :bubbles true}))
        (should= nil (.querySelector el ".layout-popover")))
      (.remove el)))

  (it "uses the Isaac logo as the tab icon when the host sets none"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret"))
    (let [el (js/document.createElement "div")]
      (sut/mount-transcript! el)
      (swap! sut/store actions/apply-action [:settings/loaded] {:value {:text {}}})
      (should= "/lido/public/icons/isaac-64.png" (.getAttribute (.querySelector js/document "link[rel=icon]") "href"))))

  (it "sets the page title, icon and host colors from settings"
    (let [el (js/document.createElement "div")]
      (sut/mount-transcript! el)
      (swap! sut/store actions/apply-action [:settings/loaded]
             {:value {:text {:title "Beacon"} :icon "/lido/icon" :colors {"accent" "#2f6f8f"}}})
      (should= "Beacon" (.-title js/document))
      (should= "/lido/icon" (.getAttribute (.querySelector js/document "link[rel=icon]") "href"))
      (should= "#2f6f8f" (.. js/document -documentElement -style (getPropertyValue "--accent")))
      (should= "/lido/icon" (.getAttribute (.querySelector el ".host-icon") "src"))))

  (it "opens the settings sheet and restores focus on Escape"
    (let [el (js/document.createElement "div")]
      (.appendChild (.-body js/document) el)
      (sut/mount-transcript! el)
      (let [gear (.querySelector el "[aria-label='Account']")]
        (should gear)
        (should= nil (.querySelector el "[aria-label='Tool display']"))
        (.focus gear)
        (.click gear)
        (.click (.querySelector el ".user-menu-item"))
        (should (.querySelector el ".settings-sheet"))
        (should (.contains (.querySelector el ".settings-sheet") (.-activeElement js/document)))
        (.dispatchEvent js/document (js/KeyboardEvent. "keydown" #js {:key "Escape" :bubbles true}))
        (should= nil (.querySelector el ".settings-sheet"))
        (should= gear (.-activeElement js/document)))
      (.remove el)))

  (it "changes the default crew in the dropdown and restores it after reload"
    (let [el (js/document.createElement "div")]
      (sut/mount-transcript! el)
      (swap! sut/store actions/apply-action [:crews/loaded]
             {:value {:crews ["atticus" "cordelia"] :default "cordelia"}})
      (.click (.querySelector el ".account-button"))
      (.click (.querySelector el ".user-menu-item"))
      (let [choice (.querySelector el "#preferred-crew")]
        (set! (.-value choice) "atticus")
        (.dispatchEvent choice (js/Event. "change" #js {:bubbles true})))
      (should= "atticus" (:new-crew @sut/store))
      (sut/mount! el)
      (should= nil (:tool-display @sut/store))
    (should= "atticus" (:preferred-crew @sut/store))
      (.remove el)))

  (it "loads cookie settings and selects a saved crew after the host's crew list arrives"
    (set! (.-cookie js/document)
          (str "lido_settings=" (js/encodeURIComponent "{\"tool-display\":\"expanded\",\"crew\":\"atticus\"}")
               "; Path=/lido; SameSite=Lax"))
    (sut/mount! (js/document.createElement "div"))
    (should= nil (:tool-display @sut/store))
    (should= "atticus" (:preferred-crew @sut/store))
    (swap! sut/store actions/apply-action [:crews/loaded]
           {:value {:crews ["atticus" "cordelia"] :default "cordelia"}})
    (should= "atticus" (:new-crew @sut/store)))

  (it "closes the settings sheet on outside click but not an inside click"
    (let [el (js/document.createElement "div")]
      (sut/mount-transcript! el)
      (.click (.querySelector el ".account-button"))
      (.click (.querySelector el ".user-menu-item"))
      (.click (.querySelector el ".settings-sheet"))
      (should (.querySelector el ".settings-sheet"))
      (.click (.querySelector el ".settings-backdrop"))
      (should= nil (.querySelector el ".settings-sheet"))))

  (it "highlights Gherkin in the rendered conversation"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon" :messages
                             [{:role :assistant :text "```gherkin\nFeature: Harbor\n```"}]))
    (should= "Feature:" (text-of (mounted) ".reply-markdown .tok-keyword")))

  (it "renders a wide table inside the reply without widening the conversation"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"
                             :messages [{:role :assistant
                                         :text "File | Lines\n--- | ---:\n`src/marigold/beacon.clj` | 42"}]))
    (let [el (mounted)
          wrapper (.querySelector el ".reply-markdown .table-scroll")]
      (.appendChild (.-body js/document) el)
      (set! (.. el -style -width) "320px")
      (should= "42" (text-of el "td.align-right"))
      (should= "src/marigold/beacon.clj" (text-of el "td code"))
      (should= "auto" (.. js/window (getComputedStyle wrapper) -overflowX))
      (should (<= (.-clientWidth wrapper) (.-clientWidth (.querySelector el ".message.assistant"))))
      (.remove el)))

  (it "a long unbroken string in the reader's own message wraps instead of widening the conversation"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"
                             :messages [{:role :user
                                         ;; no hyphens or spaces: nowhere a line may normally break
                                         :text (str "Check " (apply str (repeat 12 "6ba89b431cdc41219ac8ebf6fe8aeb6a")) " now")}]))
    (let [el (mounted)]
      (.appendChild (.-body js/document) el)
      (set! (.. el -style -width) "900px")
      (let [bubble (.querySelector el ".message.user")
            transcript (.querySelector el ".transcript")]
        ;; within a pixel: Linux fonts round sub-pixel widths up
        (should= true (or (<= (.-scrollWidth bubble) (inc (.-clientWidth bubble)))
                          [:bubble (.-scrollWidth bubble) (.-clientWidth bubble)]))
        (should= true (or (<= (.-scrollWidth transcript) (inc (.-clientWidth transcript)))
                          [:transcript (.-scrollWidth transcript) (.-clientWidth transcript)])))
      (.remove el)))

  (it "a running tool settles to success and clicking its card opens and closes the result"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon" :busy? true))
    (sut/stream-event! {:type "tool-call" :session "lido-beacon" :id "call-1" :tool "fs__grep" :summary "grep lettuce"})
    (should (.querySelector (mounted) ".tool-run .spinner"))
    (sut/stream-event! {:type "tool-result" :session "lido-beacon" :id "call-1" :status "ok" :result "Found lettuce"})
    (should= nil (.querySelector (mounted) ".tool-ok"))
    (should= nil (.querySelector (mounted) ".tool-result"))
    (let [el (mounted)]
      (.dispatchEvent (.querySelector el ".tool-run")
                      (js/Event. "click" #js {:bubbles true}))
      (sut/render! el @sut/store)
      (.dispatchEvent (.querySelector el ".tool-head") (js/Event. "click" #js {:bubbles true}))
      (sut/render! el @sut/store)
      (should= "Found lettuce" (text-of el ".tool-result pre"))
      (.dispatchEvent (.querySelector el ".tool-head") (js/Event. "click" #js {:bubbles true}))
      (sut/render! el @sut/store)
      (should= nil (.querySelector el ".tool-result")))
    (should (text-of (mounted) ".thinking"))
    (sut/stream-event! {:type "turn-end" :session "lido-beacon"})
    (should= nil (.querySelector (mounted) ".thinking")))

  (it "copies plain code from highlighted replies and confirms the copy"
    (let [copied (atom nil)
          clipboard (.-clipboard js/navigator)
          original (.-writeText clipboard)]
      (set! (.-writeText clipboard) (fn [text] (reset! copied text)  #js {:then (fn [done] (done))}))
      (try
        (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"
                                 :messages [{:role :assistant :text "```clojure\n(plant :beets)\n```"}]))
        (let [el (mounted)]
          (.click (.querySelector el ".reply-markdown .copy-code"))
          (should= "(plant :beets)" @copied)
          (should= "Copied" (.getAttribute (.querySelector el ".copy-code") "aria-label"))
          (should= "Copied" (text-of el ".copy-code")))
        (finally (set! (.-writeText clipboard) original)))))

  (it "copies the plain text of a highlighted tool result"
    (let [copied (atom nil)
          clipboard (.-clipboard js/navigator)
          original (.-writeText clipboard)]
      (set! (.-writeText clipboard) (fn [text] (reset! copied text) #js {:then (fn [done] (done))}))
      (try
        (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"
                                 :messages [{:role :tool :id "t1" :tool "fs__read" :status "ok"
                                             :result "(plant :beets)" :open? true}]))
        (let [el (mounted)]
          (.click (.querySelector el ".tool-run"))
          (sut/render! el @sut/store)
          (.click (.querySelector el ".tool-result .copy-code"))
          (should= "(plant :beets)" @copied)
          (should= "Copied" (.getAttribute (.querySelector el ".tool-result .copy-code") "aria-label")))
        (finally (set! (.-writeText clipboard) original)))))

  (it "an errored tool opens its result by default and clicking it closes the result"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"))
    (sut/stream-event! {:type "tool-call" :session "lido-beacon" :id "call-2" :tool "exec__run" :summary "run ls"})
    (sut/stream-event! {:type "tool-result" :session "lido-beacon" :id "call-2" :status "error" :result "Permission denied"})
    (let [el (mounted)]
      (should= "✗" (text-of el ".tool-error"))
      (should= "Permission denied" (text-of el ".tool-result pre"))
      (.dispatchEvent (.querySelector el ".tool-head") (js/Event. "click" #js {:bubbles true}))
      (sut/render! el @sut/store)
      (should= nil (.querySelector el ".tool-result"))))

  (it "starter chips create and send without a prior session"
    (should= "Surprise me" (:last-sent @harness/created-state))
    (should-contain "Surprise me" @harness/created-message)
    (should-contain "atticus" @harness/created-request))

  (it "reconnects a dropped stream and reloads the open conversation"
    (should (> @harness/reconnected-count 1))
    (should= "Is the beacon lit?" (get-in @harness/reconnected-conversation [0 :text])))

  (it "searches the host and clears back to Lido's list"
    (should= "harbor" (get-in @harness/search-state [:sessions 0 :id]))
    (should= "lido-beacon" (get-in @harness/cleared-state [:sessions 0 :id])))

  (it "keeps an opened search result in Lido's list"
    (should= "harbor" (:current @harness/search-opened-state))
    (should= "harbor" (get-in @harness/search-opened-state [:sessions 0 :id])))

  (it "New chat posts and opens the new session"
    (should= "lido-new" (:current @harness/created-state))
    (should= "/lido/sessions/lido-new" @harness/created-url)
    (should-contain "atticus" @harness/created-request)
    (should= nil (.querySelector (mounted) "#session-title")))

)

(describe "slash commands in the browser"
  (it "opens on slash, moves with arrows, fills with Enter and closes on Escape"
    (reset! sut/store (-> (assoc actions/initial-state :token "phone-secret" :current "beacon")
                          (actions/apply-action [:commands/loaded]
                            {:value {:commands [{:name "crew" :description "Crew"}
                                                {:name "status" :description "Status"}]}})))
    (let [el (js/document.createElement "div")]
      (sut/mount-transcript! el)
      (let [input (.querySelector el ".composer textarea")]
        (set! (.-value input) "/")
        (.dispatchEvent input (js/Event. "input" #js {:bubbles true}))
        (should= 2 (.-length (.querySelectorAll el ".command-option")))
        (.dispatchEvent input (js/KeyboardEvent. "keydown" #js {:key "ArrowDown" :bubbles true}))
        (should= "true" (.getAttribute (.querySelector el ".command-option:nth-child(2)") "aria-selected"))
        (.dispatchEvent input (js/KeyboardEvent. "keydown" #js {:key "Enter" :bubbles true}))
        (should= "/status " (:draft @sut/store))
        (should= nil (.querySelector el ".command-menu"))
        (set! (.-value input) "/")
        (.dispatchEvent input (js/Event. "input" #js {:bubbles true}))
        (.dispatchEvent input (js/KeyboardEvent. "keydown" #js {:key "Escape" :bubbles true}))
        (should= nil (.querySelector el ".command-menu")))))
  (it "renders the command event without a caret or thinking line and clears busy at turn end"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon" :busy? true
                             :last-sent "/status" :messages [{:role :user :text "/status"}]))
    (let [el (js/document.createElement "div")]
      (sut/mount-transcript! el)
      (sut/stream-event! {:type "command" :session "lido-beacon" :command "status" :text "Crew: cordelia"})
      (sut/stream-event! {:type "turn-end" :session "lido-beacon"})
      (should= "Crew: cordelia" (text-of el ".command-output"))
      (should= "/status" (text-of el ".command-label"))
      (should= nil (.querySelector el ".caret"))
      (should= nil (.querySelector el ".thinking"))
      (should= false (:busy? @sut/store)))))

(describe "tool runs reopened from history in the browser"
  (it "expands only the run that was clicked"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "beacon"))
    (let [el (js/document.createElement "div")
          expanded (fn [] (mapv #(= "true" (.getAttribute % "aria-expanded")) (array-seq (.querySelectorAll el ".tool-run"))))]
      (sut/mount-transcript! el)
      (swap! sut/store actions/apply-action [:session/loaded]
             {:value {:messages [{:role "user" :text "Find lettuce"}
                                 {:role "tool" :id "a" :tool "fs__grep" :summary "grep lettuce" :status "ok" :result "found"}
                                 {:role "assistant" :text "Found it"}
                                 {:role "tool" :id "b" :tool "fs__read" :summary "read garden.txt" :status "ok" :result "kale"}
                                 {:role "assistant" :text "Read it"}]}})
      (.click (.querySelector el ".tool-run"))
      (should= [true false] (expanded))
      (.click (.querySelector el ".tool-head"))
      (should= 1 (.-length (.querySelectorAll el ".tool-result"))))))

(describe "a send the server never took, in the browser"
  (it "puts the message back in the composer, stops working and says so"
    (let [state @harness/send-failed-state]
      (should= nil (when (:timed-out state) (select-keys state [:busy? :draft :flash :current :token :messages :auth-message])))
      (should= false (:busy? state))
      (should= "Status?" (:draft state))
      (should= [] (vec (:messages state)))
      (should= "Not sent: Isaac didn't answer. Your message is back in the composer." (get-in state [:flash :text])))))

(describe "copy on select in the browser"
  (it "copies selected conversation text, but not a selection in the composer"
    (let [el (js/document.createElement "div")
          copied (atom [])
          original (.getOwnPropertyDescriptor js/Object js/navigator "clipboard")]
      (set! (.-innerHTML el) "<p class='said'>Tide at noon</p><textarea>draft text</textarea>")
      (.appendChild (.-body js/document) el)
      (.defineProperty js/Object js/navigator "clipboard"
                       #js {:configurable true
                            :value #js {:writeText (fn [text] (swap! copied conj text) (js/Promise.resolve nil))}})
      (try
        (let [range (js/document.createRange)]
          (.selectNodeContents range (.querySelector el ".said"))
          (.removeAllRanges (.getSelection js/window))
          (.addRange (.getSelection js/window) range)
          (sut/copy-selection!)
          (should= ["Tide at noon"] @copied)
          (let [field (.querySelector el "textarea")]
            (.focus field)
            (.select field)
            (sut/copy-selection!)
            (should= ["Tide at noon"] @copied)))
        (finally
          (if original
            (.defineProperty js/Object js/navigator "clipboard" original)
            (js-delete js/navigator "clipboard"))
          (.removeAllRanges (.getSelection js/window))
          (.remove el)))))
  (it "flashes a note and clears it"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret"))
    (sut/flash! "Copied to clipboard")
    (should= "Copied to clipboard" (get-in @sut/store [:flash :text]))))

(describe "split view in the browser"
  (it "typing goes to the pane whose box has the cursor, and focus returns to the focused pane's box"
    (.replaceState js/history nil "" "/lido")
    (reset! sut/store (assoc actions/initial-state :token "phone-secret"))
    (let [el (js/document.createElement "div")]
      (.appendChild (.-body js/document) el)
      (try
        (with-redefs [sut/open-session! (fn [_ _] nil)]
          (sut/mount-transcript! el)
          (sut/dispatch! {} [[:route/changed "/lido/sessions/lido-beacon?panes=lido-beacon,harbor&layout=2"]]))
        (swap! sut/store actions/apply-action [:session/pane-loaded "lido-beacon"] {:value {:messages []}})
        (swap! sut/store actions/apply-action [:session/pane-loaded "harbor"] {:value {:messages []}})
        (should= 0 (:focused @sut/store))
        (let [boxes (vec (array-seq (.querySelectorAll el ".composer textarea")))
              second-box (nth boxes 1)]
          (should= (first boxes) (sut/in-focused-pane ".composer textarea"))
          (.focus second-box)
          (should= 1 (:focused @sut/store))
          (should= second-box (sut/in-focused-pane ".composer textarea"))
          (set! (.-value second-box) "Only here")
          (.dispatchEvent second-box (js/Event. "input" #js {:bubbles true}))
          (should= ["" "Only here"] (mapv #(or (:draft %) "") (:panes @sut/store)))
          (should= "" (.-value (first (array-seq (.querySelectorAll el ".composer textarea"))))))
        (finally (.remove el)))))
  (it "grows every pane's box for wrapped lines, up to half its pane, and keeps its place when capped"
    (.replaceState js/history nil "" "/lido")
    (reset! sut/store (assoc actions/initial-state :token "phone-secret"))
    (let [el (js/document.createElement "div")
          boxes (fn [] (vec (array-seq (.querySelectorAll el ".composer textarea"))))
          type! (fn [index text]
                  (let [box (nth (boxes) index)]
                    (.focus box)
                    (set! (.-value box) text)
                    (.dispatchEvent box (js/Event. "input" #js {:bubbles true}))))]
      (.appendChild (.-body js/document) el)
      (try
        (with-redefs [sut/open-session! (fn [_ _] nil)]
          (sut/mount-transcript! el)
          (sut/dispatch! {} [[:route/changed "/lido/sessions/lido-beacon?panes=lido-beacon,harbor&layout=2"]]))
        (doseq [pane (array-seq (.querySelectorAll el ".split-grid > .pane"))]
          (set! (.. pane -style -height) "300px")
          (set! (.. pane -style -width) "320px"))
        (type! 1 "Lit")
        (let [one-line (.-clientHeight (nth (boxes) 1))]
          (type! 1 (str/join " " (repeat 14 "Beacon")))
          (let [box (nth (boxes) 1)]
            (should= 1 (.-rows box))
            (should (< one-line (.-clientHeight box)))
            (should= (.-scrollHeight box) (.-clientHeight box))))
        (type! 1 (str/join " " (repeat 300 "Beacon")))
        (let [box (nth (boxes) 1)]
          (should= 150 (.-offsetHeight box))
          (should= "auto" (.. box -style -overflowY))
          (set! (.-scrollTop box) 200)
          (swap! sut/store actions/apply-action [:time/tick] {:value 1})
          (should= 200 (.-scrollTop (nth (boxes) 1))))
        (finally (.remove el)))))
  (it "shows each pane loading, then opens every pane at its newest message"
    (.replaceState js/history nil "" "/lido")
    (reset! sut/store (assoc actions/initial-state :token "phone-secret"))
    (let [el (js/document.createElement "div")
          page (fn [label] {:messages (mapv #(hash-map :role "assistant" :text (str label " update " %)) (range 30))})]
      (.appendChild (.-body js/document) el)
      (try
        (with-redefs [sut/open-session! (fn [_ _] nil)]
          (sut/mount-transcript! el)
          (sut/dispatch! {} [[:route/changed "/lido/sessions/harbor?panes=lido-beacon,harbor&layout=2"]]))
        (should= 2 (.-length (.querySelectorAll el ".session-loading")))
        (should= nil (.querySelector el ".session-start"))
        (doseq [transcript (array-seq (.querySelectorAll el ".transcript"))]
          (set! (.. transcript -style -height) "120px")
          (set! (.. transcript -style -overflowY) "auto")
          (set! (.. transcript -style -flex) "none"))
        (swap! sut/store actions/apply-action [:session/pane-loaded "lido-beacon"] {:value (page "Beacon")})
        (swap! sut/store actions/apply-action [:session/pane-loaded "harbor"] {:value (page "Harbor")})
        (should= 0 (.-length (.querySelectorAll el ".session-loading")))
        (should= [true true]
                 (mapv #(and (< 120 (.-scrollHeight %))
                             (= (- (.-scrollHeight %) (.-clientHeight %)) (.-scrollTop %)))
                       (array-seq (.querySelectorAll el ".transcript"))))
        (finally (.remove el)))))
  (it "changing layouts replaces the URL and opening a session pushes a new grid"
    (.replaceState js/history nil "" "/lido/sessions/lido-beacon")
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"
                             :sessions [{:id "lido-beacon" :label "Beacon"} {:id "lido-seeds" :label "Seeds"}]))
    (let [el (js/document.createElement "div")]
      (sut/mount-transcript! el)
      (sut/dispatch! {} [[:layout/set 2]])
      (should= "/lido/sessions/lido-beacon?panes=lido-beacon,lido-seeds&layout=2"
               (str (.-pathname js/location) (.-search js/location)))
      (sut/dispatch! {} [[:pane/focus 1]])
      (sut/dispatch! {} [[:session/open "lido-seeds"]])
      (should= "/lido/sessions/lido-seeds?panes=lido-beacon,lido-seeds&layout=2"
               (str (.-pathname js/location) (.-search js/location)))))
  (it "restores the grid from a reload route with a blank pane"
    (let [state (actions/apply-action (assoc actions/initial-state :token "phone-secret")
                                      [:route/changed "/lido/sessions/lido-beacon?panes=,lido-beacon&layout=2"] {})]
      (reset! sut/store state)
      (let [el (mounted)]
        (should= 2 (.-length (.querySelectorAll el ".pane")))
        (should= "Open a session here" (text-of el ".slot-heading"))
        (should= "lido-beacon" (:current @sut/store)))))
  (it "keeps the rail folded across a mount and shows only the focused pane on a phone"
    (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"
                             :sessions [{:id "lido-beacon"} {:id "lido-seeds"}]))
    (let [el (js/document.createElement "div")]
      (sut/mount-transcript! el)
      (sut/dispatch! {} [[:layout/set 2]])
      (sut/dispatch! {} [[:sidebar/toggle]])
      (should (.querySelector el ".sessions-rail"))
      (should= "true" (.getItem js/localStorage sut/SIDEBAR-KEY))
      (should= 2 (.-length (.querySelectorAll el ".pane")))
      (try
        (set! (.. el -style -width) "375px")
        (should= 1 (count (filter #(= "focused" (some-> % .-className (.split " ") first))
                                  (array-seq (.querySelectorAll el ".pane")))))
        (finally (.removeItem js/localStorage sut/SIDEBAR-KEY))))))

(describe "child session in the browser"
  (before (.replaceState js/history nil "" "/lido")
          (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "beacon" :session-label "Beacon")))
  (it "shows a spinning child and opens its pane when clicked"
    (let [el (js/document.createElement "div")]
      (sut/mount-transcript! el)
      (sut/stream-event! {:type "subagent" :session "beacon" :subagent "scout"
                          :label "Fetch tides" :status "running"})
      (should= "Fetch tides" (text-of el ".subagent-label"))
      (should (.querySelector el ".subagent-spin"))
      (.click (.querySelector el ".subagent"))
      (should= ["beacon" "scout"] (mapv :current (:panes @sut/store)))
      (should= "Fetch tides" (:session-label @sut/store)))))

(defn- paste-image! [el]
  (let [file (js/File. #js ["image"] "lamp.png" #js {:type "image/png"})]
    (.dispatchEvent (.querySelector el ".composer")
                    (doto (js/Event. "paste" #js {:bubbles true :cancelable true})
                      (aset "clipboardData" #js {:files #js [file]})))))

(describe "composer files in the browser"
  (before (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "beacon")))
  (it "pasting an image uploads its thumbnail, waits for completion, then sends its id and shows the image"
    (let [requests (atom [])
          upload (atom nil)
          xhr (fn []
                (let [request (js/EventTarget.)]
                  (aset request "upload" (js/EventTarget.))
                  (aset request "open" (fn [method url] (swap! requests conj [method url])))
                  (aset request "setRequestHeader" (fn [name value] (swap! requests conj [name value])))
                  (aset request "send" (fn [file] (reset! upload [request file])))
                  request))]
      (with-redefs [sut/upload-request xhr
                    sut/request-json (fn [url options]
                                       (swap! requests conj [url options])
                                       (immediate-response
                                         (if (str/includes? url "/attachments/")
                                           #js {:ok true :blob (fn [] (js/Blob. #js ["image"] #js {:type "image/png"}))}
                                           #js {:ok true :status 202 :json (fn [] #js {:session "beacon"})})))]
        (let [el (js/document.createElement "div")]
          (sut/mount-transcript! el)
          (paste-image! el)
          (should= "lamp.png" (text-of el ".attachment-chip span"))
          (should (.querySelector el ".attachment-chip img"))
          (should= ["POST" "/lido/api/sessions/beacon/attachments"] (first @requests))
          (should= ["Authorization" "Bearer phone-secret"] (second @requests))
          (should= "lamp.png" (.-name (second @upload)))
          (should= true (.-disabled (.querySelector el ".phone-send")))
          (sut/dispatch! {} [[:message/send]])
          (should= [] (:messages @sut/store))
          (should= 1 (count (:attachments @sut/store)))
          (aset (first @upload) "status" 201)
          (aset (first @upload) "responseText" "{\"id\":\"abc\",\"name\":\"lamp.png\",\"media-type\":\"image/png\",\"bytes\":5}")
          (.dispatchEvent (first @upload) (js/Event. "load"))
          (should= false (.-disabled (.querySelector el ".phone-send")))
          (sut/dispatch! {} [[:message/send]])
          (should= "" (get-in @sut/store [:messages 0 :text]))
          (should= "abc" (get-in @sut/store [:messages 0 :attachments 0 :id]))
          (let [[url options] (last (filter #(str/ends-with? (first %) "/messages") @requests))
                img (.querySelector el ".message.user .message-attachment img")]
            (should= "/lido/api/sessions/beacon/messages" url)
            (should= ["abc"] (js->clj (.-attachments (js/JSON.parse (.-body options)))))
            (should= "/lido/api/sessions/beacon/attachments/abc-lamp.png" (.getAttribute img "data-attachment"))
            (should (str/starts-with? (.-src img) "blob:"))
            (should (some (fn [[path opts]]
                            (and (= path (.getAttribute img "data-attachment"))
                                 (= "Bearer phone-secret" (aget (.-headers opts) "Authorization"))))
                          @requests)))))))
  (it "removing an image clears its chip and disables Send"
    (with-redefs [sut/upload-request (fn [] (let [request (js/EventTarget.)]
                                          (aset request "upload" (js/EventTarget.))
                                          (aset request "open" (fn [& _]))
                                          (aset request "setRequestHeader" (fn [& _]))
                                          (aset request "send" (fn [& _]))
                                          request))]
      (let [el (js/document.createElement "div")]
        (sut/mount-transcript! el)
        (paste-image! el)
        (.click (.querySelector el ".attachment-chip button"))
        (should= nil (.querySelector el ".attachment-chip"))
        (should= true (.-disabled (.querySelector el ".phone-send")))))))

(defn- chatter-line [session text]
  (js/JSON.stringify (clj->js {:type "chatter" :session session :text text})))

(defn- type! [el text]
  (let [box (.querySelector el ".composer textarea")]
    (set! (.-value box) text)
    (.dispatchEvent box (js/Event. "input" #js {:bubbles true}))))

(describe "keeping up with a busy conversation"

  (before (.replaceState js/history nil "" "/lido")
          (widgets/clear!)
          (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon" :busy? true
                                   :time-zone "America/Denver" :now 1796679000000
                                   :messages [{:role :user :text "Is the beacon lit?"}
                                              {:role :assistant :text "It was lit at dusk."}
                                              {:role :assistant :text "Checking" :pending? true}])))

  (it "draws a burst of streamed text once, on the next frame"
    (let [el (js/document.createElement "div")
          frames (atom [])
          draws (atom 0)
          render! sut/render!]
      (sut/mount-transcript! el)
      (with-redefs [sut/next-frame! (fn [f] (swap! frames conj f))
                    sut/render! (fn [el state] (swap! draws inc) (render! el state))]
        (sut/receive-events! [(chatter-line "lido-beacon" " the") (chatter-line "lido-beacon" " lamp")])
        (sut/receive-events! [(chatter-line "lido-beacon" " now")])
        (should= 0 @draws)
        (should= 1 (count @frames))
        ((first @frames))
        (should= 1 @draws)
        (should-contain "Checking the lamp now" (text-of el ".transcript"))
        (sut/receive-events! [(chatter-line "lido-beacon" ".")])
        (should= 2 (count @frames))
        ((second @frames)))))

  (it "shows typing at once, with any streamed text still waiting for its frame"
    (let [el (js/document.createElement "div")
          frames (atom [])
          draws (atom 0)
          render! sut/render!]
      (sut/mount-transcript! el)
      (with-redefs [sut/next-frame! (fn [f] (swap! frames conj f))
                    sut/render! (fn [el state] (swap! draws inc) (render! el state))]
        (sut/receive-events! [(chatter-line "lido-beacon" " the lamp")])
        (type! el "Thanks")
        (should= "Thanks" (:draft @sut/store))
        (should-contain "Checking the lamp" (text-of el ".transcript"))
        ((first @frames))
        (should= 1 @draws))))

  (it "formats only the messages that changed"
    (let [el (js/document.createElement "div")
          formatted (atom [])
          render markdown/render]
      (sut/mount-transcript! el)
      (with-redefs [markdown/render (fn [text] (swap! formatted conj text) (render text))]
        (swap! sut/store actions/apply-action [:time/tick] {:value 1796679001000})
        (type! el "Thanks")
        (should= [] @formatted)
        (sut/stream-event! {:type "chatter" :session "lido-beacon" :text " the lamp"})
        (should= ["Checking the lamp"] @formatted))))

  (it "measures a message box again only when its text or its room changes"
    (let [el (js/document.createElement "div")
          measured (atom 0)
          resize! sut/resize-composer!
          tick! #(swap! sut/store actions/apply-action [:time/tick] {:value %})]
      (.appendChild (.-body js/document) el)
      (try
        (with-redefs [sut/resize-composer! (fn [box] (swap! measured inc) (resize! box))]
          (sut/mount-transcript! el)
          (should= 1 @measured)
          (tick! 1796679001000)
          (should= 1 @measured)
          (type! el "Thanks")
          (should= 2 @measured)
          (set! (.. (.querySelector el ".composer textarea") -style -maxWidth) "90px")
          (tick! 1796679002000)
          (should= 3 @measured))
        (finally (.remove el)))))

  (it "still opens and closes a run of tools it has already drawn"
    (let [el (js/document.createElement "div")]
      (swap! sut/store assoc :messages [{:role :tool :id "t1" :tool "exec__run" :summary "light lamp" :status "ok" :result "lit"}])
      (sut/mount-transcript! el)
      (should= nil (.querySelector el ".tool-calls"))
      (.click (.querySelector el ".tool-run"))
      (should-contain "light lamp" (text-of el ".tool-calls"))
      (.click (.querySelector el ".tool-run"))
      (should= nil (.querySelector el ".tool-calls")))))

(defn- key! [target key & [options]]
  (.dispatchEvent target (js/KeyboardEvent. "keydown" (clj->js (merge {:key key :bubbles true :cancelable true} options)))))

(defn- with-requests
  "Runs `f` with Lido's requests recorded and answered with `response`."
  [response f]
  (let [requests (atom [])]
    (with-redefs [sut/request-json (fn [path options]
                                     (swap! requests conj [(or (aget options "method") "GET") path])
                                     (immediate-response response))]
      (f requests))))

(defn- answered [value] #js {:ok true :status 200 :json (fn [] (clj->js value))})

(describe "sessions that wait for the reader"

  (before (.replaceState js/history nil "" "/lido")
          (widgets/clear!)
          (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon" :session-crew "cordelia")))

  (it "stop waiting when they are on a visible screen, and go on waiting on a hidden one"
    (let [waiting {:type "active" :active [{:id "lido-beacon" :label "Beacon" :state "your-turn"}
                                           {:id "lido-harbor" :label "Harbor" :state "your-turn"}]}
          ids #(mapv :id (:active @sut/store))]
      (with-requests (answered {:seen true})
        (fn [requests]
          (with-redefs [sut/visible? (constantly false)]
            (sut/stream-event! waiting)
            (should= ["lido-beacon" "lido-harbor"] (ids))
            (should= [] @requests))
          (with-redefs [sut/visible? (constantly true)]
            (sut/mark-looked-at!)
            (should= ["lido-harbor"] (ids))
            (sut/mark-looked-at!)
            (should= [["POST" "/lido/api/sessions/lido-beacon/seen"]] @requests)))))))

(describe "an update to Lido"

  (before (.replaceState js/history nil "" "/lido")
          (.removeItem js/sessionStorage "isaac.lido.drafts"))

  (it "waits for a click, then refreshes and gives back what was written in every pane"
    (.replaceState js/history nil "" "/lido/sessions/beacon?layout=2&panes=beacon,harbor")
    (let [el (js/document.createElement "div") reloads (atom 0)]
      (.appendChild (.-body js/document) el)
      (try
        (.setItem js/localStorage sut/TOKEN-KEY "phone-secret")
        (with-redefs [sut/reload-page! #(swap! reloads inc)]
          (sut/mount! el)
          (swap! sut/store actions/apply-action [:draft/set] {:value "And the south pier"})
          (sut/dispatch! {} [[:pane/focus 1]])
          (swap! sut/store actions/apply-action [:draft/set] {:value "Is the tide in"})
          (sut/stream-event! {:type "version" :version "spring"})
          (should= nil (.querySelector el ".update-notice"))
          (sut/stream-event! {:type "version" :version "summer"})
          (should= 0 @reloads)
          (.click (.querySelector el ".update-refresh"))
          (should= 1 @reloads)
          (sut/mount! el)
          (should= ["beacon" "harbor"] (mapv :current (:panes @sut/store)))
          (should= ["And the south pier" "Is the tide in"] (mapv :draft (:panes @sut/store)))
          (should= nil (.getItem js/sessionStorage "isaac.lido.drafts")))
        (finally (.removeItem js/localStorage sut/TOKEN-KEY) (.remove el)))))

  (it "goes away on Not now"
    (let [el (js/document.createElement "div")]
      (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "beacon" :page-version "spring"))
      (sut/mount-transcript! el)
      (sut/stream-event! {:type "version" :version "summer"})
      (.click (.querySelector el ".update-later"))
      (should= nil (.querySelector el ".update-notice")))))

(describe "stopping the running turn"

  (before (.replaceState js/history nil "" "/lido")
          (widgets/clear!)
          (reset! sut/store (assoc actions/initial-state :token "phone-secret" :current "lido-beacon"
                                   :session-crew "cordelia" :busy? true)))

  (it "asks on Escape, takes it back on another key or a click, and stops on Escape twice"
    (with-requests (answered {:cancelled true})
      (fn [requests]
        (let [el (js/document.createElement "div")
              line #(text-of el ".status-crew")
              asking "Press Escape again to cancel the turn."]
          (.appendChild (.-body js/document) el)
          (try
            (sut/mount-transcript! el)
            (let [box (.querySelector el ".composer textarea")]
              (key! box "Escape")
              (should= asking (line))
              (key! box "a")
              (should= "Cordelia is working" (line))
              (key! box "Escape")
              (.click (.querySelector el ".transcript"))
              (should= "Cordelia is working" (line))
              (key! box "Escape")
              (key! box "Escape" {:repeat true})
              (should= asking (line))
              (should= [] @requests)
              (key! box "Escape")
              (should= "Stopping…" (line))
              (should= nil (.querySelector el ".stop-turn"))
              (should= [["POST" "/lido/api/sessions/lido-beacon/cancel"]] @requests)
              (key! box "Escape")
              (should= 1 (count @requests))
              (sut/stream-event! {:type "turn-end" :session "lido-beacon"})
              (should= nil (.querySelector el ".thinking")))
            (finally (.remove el)))))))

  (it "closes the slash-command menu on the first Escape without asking"
    (with-requests (answered {:cancelled true})
      (fn [_]
        (let [el (js/document.createElement "div")]
          (.appendChild (.-body js/document) el)
          (try
            (swap! sut/store assoc :commands {"lido-beacon" [{:name "status" :description "Status"}]})
            (sut/mount-transcript! el)
            (type! el "/st")
            (key! (.querySelector el ".composer textarea") "Escape")
            (should= true (:command-menu-closed? @sut/store))
            (should= "Cordelia is working" (text-of el ".status-crew"))
            (finally (.remove el)))))))

  (it "stops with one press of Stop"
    (with-requests (answered {:cancelled true})
      (fn [requests]
        (let [el (js/document.createElement "div")]
          (.appendChild (.-body js/document) el)
          (try
            (sut/mount-transcript! el)
            (.click (.querySelector el ".stop-turn"))
            (should= "Stopping…" (text-of el ".status-crew"))
            (should= [["POST" "/lido/api/sessions/lido-beacon/cancel"]] @requests)
            (finally (.remove el)))))))

  (it "gives what waits to the running turn with one press of Send now"
    (with-requests (answered {:joined 1})
      (fn [requests]
        (let [el (js/document.createElement "div")]
          (.appendChild (.-body js/document) el)
          (try
            (swap! sut/store assoc :queued [{:text "Check the lens"}])
            (sut/mount-transcript! el)
            (.click (.querySelector el ".send-now"))
            (should= "Cordelia is working" (text-of el ".status-crew"))
            (should= "Cordelia will read this after the current step" (text-of el ".queued-label"))
            (should= [["POST" "/lido/api/sessions/lido-beacon/join"]] @requests)
            (finally (.remove el)))))))

  (it "waits on Enter, joins on Ctrl-Enter, and sends what waits when nothing is typed"
    (doseq [modifier ["ctrlKey" "metaKey"]]
      (with-requests (answered {})
        (fn [requests]
          (let [el     (js/document.createElement "div")
                enter! (fn [modified?]
                         (let [options #js {:key "Enter" :bubbles true :cancelable true}]
                           (when modified? (aset options modifier true))
                           (.dispatchEvent (.querySelector el ".composer textarea")
                                           (js/KeyboardEvent. "keydown" options))))]
            (.appendChild (.-body js/document) el)
            (swap! sut/store assoc :queued [])
            (try
              (sut/mount-transcript! el)
              (type! el "Check the lens")
              (enter! false)
              (should= "Waiting for Cordelia to finish" (text-of el ".queued-label"))
              (enter! true)
              (should= [{:text "Check the lens" :joining? true}] (:queued @sut/store))
              (type! el "And the wick")
              (enter! true)
              (should= [true true] (mapv :joining? (:queued @sut/store)))
              (should= ["/lido/api/sessions/lido-beacon/messages"
                        "/lido/api/sessions/lido-beacon/join"
                        "/lido/api/sessions/lido-beacon/messages"] (mapv second @requests))
              (finally (.remove el))))))))

  (it "shows its own message once, and another page's as well"
    (let [bodies (atom [])
          el     (js/document.createElement "div")
          shown  #(mapv :text (filter (fn [m] (= :user (keyword (:role m)))) (:messages @sut/store)))]
      (with-redefs [sut/request-json (fn [_ options]
                                       (swap! bodies conj (js->clj (js/JSON.parse (aget options "body")) :keywordize-keys true))
                                       (immediate-response (answered {})))]
        (.appendChild (.-body js/document) el)
        (swap! sut/store assoc :queued [] :busy? false :messages [])
        (try
          (sut/mount-transcript! el)
          (type! el "Check the lens")
          (.click (.querySelector el ".phone-send"))
          (let [page (:page (first @bodies))]
            (should (and (string? page) (< 8 (count page))))
            (sut/stream-event! {:type "sent" :session "lido-beacon" :text "Check the lens" :page page})
            (should= ["Check the lens"] (shown))
            (should= [] (:queued @sut/store))
            (sut/stream-event! {:type "sent" :session "lido-beacon" :text "And the wick" :page "another" :waits-for "turn"})
            (should= ["And the wick"] (mapv :text (:queued @sut/store))))
          (finally (.remove el))))))

  (it "tells the server which key or button sent each message"
    (let [sent-by (atom [])
          el      (js/document.createElement "div")
          enter!  (fn [modifier]
                    (let [options #js {:key "Enter" :bubbles true :cancelable true}]
                      (when modifier (aset options modifier true))
                      (.dispatchEvent (.querySelector el ".composer textarea") (js/KeyboardEvent. "keydown" options))))]
      (with-redefs [sut/request-json (fn [_ options]
                                       (swap! sent-by conj (aget (js/JSON.parse (aget options "body")) "sent-by"))
                                       (immediate-response (answered {})))]
        (.appendChild (.-body js/document) el)
        (swap! sut/store assoc :queued [])
        (try
          (sut/mount-transcript! el)
          (type! el "Check the lens")
          (enter! nil)
          (.click (.querySelector el ".send-now"))
          (doseq [modifier ["ctrlKey" "metaKey"]]
            (type! el "And the wick")
            (enter! modifier))
          (type! el "And the oil")
          (enter! nil)
          (enter! "ctrlKey")
          (type! el "And the glass")
          (.click (.querySelector el ".phone-send"))
          (should= ["enter" "button" "ctrl-enter" "cmd-enter" "enter" "ctrl-enter" "button"] @sent-by)
          (finally (.remove el))))))

  (it "goes back to working when nothing was stopped"
    (with-requests (answered {:cancelled false})
      (fn [requests]
        (let [el (js/document.createElement "div")]
          (sut/mount-transcript! el)
          (.click (.querySelector el ".stop-turn"))
          (should= 1 (count @requests))
          (should= "Cordelia is working" (text-of el ".status-crew"))))))

  (it "says so and goes back to working when the server doesn't answer"
    (let [failing (fn [_ _] (let [chain #js {}]
                              (aset chain "then" (fn [_] chain))
                              (aset chain "catch" (fn [callback] (callback (js/Error. "gone")) chain))
                              chain))
          el (js/document.createElement "div")]
      (with-redefs [sut/request-json failing]
        (sut/mount-transcript! el)
        (.click (.querySelector el ".stop-turn"))
        (should= "Cordelia is working" (text-of el ".status-crew"))
        (should-contain "Not stopped" (text-of el ".flash")))))

  (it "stops the pane whose Stop was pressed, not the focused one"
    (reset! sut/store (reduce #(actions/apply-action %1 %2 {})
                              (assoc actions/initial-state :token "phone-secret" :current "p0" :session-crew "cordelia")
                              [[:layout/set "2"] [:pane/focus 1] [:session/open "p1"] [:pane/focus 0]]))
    (with-requests (answered {:cancelled true})
      (fn [requests]
        (let [el (js/document.createElement "div")]
          (.appendChild (.-body js/document) el)
          (try
            (sut/mount-transcript! el)
            (doseq [id ["p0" "p1"]] (sut/stream-event! {:type "turn-start" :session id}))
            (.click (aget (.querySelectorAll el ".stop-turn") 1))
            (should= [["POST" "/lido/api/sessions/p1/cancel"]] (filterv #(= "POST" (first %)) @requests))
            (should= [nil :sent] (mapv :stopping (:panes @sut/store)))
            (finally (.remove el))))))))
