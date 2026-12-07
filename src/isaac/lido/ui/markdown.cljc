(ns isaac.lido.ui.markdown
  "Safe, small markdown-to-hiccup renderer. All source text remains text nodes."
  (:require [clojure.string :as str]))

(defn- safe-url? [url]
  (boolean (re-matches #"(?i)https?://[^\s<>]+" url)))

(def ^:private inline-pattern
  #"\[([^\]]+)\]\(([^)]+)\)|`([^`]+)`|\*\*(.+)\*\*|\*(.+?)\*|_(.+?)_")

(defn- inline [text]
  (loop [remaining text nodes []]
    (if-let [m (re-find inline-pattern remaining)]
      (let [full (first m)
            index (str/index-of remaining full)
            prefix (subs remaining 0 index)
            [link url code bold italic underscore] (rest m)
            node (cond link (if (safe-url? url)
                              [:a {:href url :target "_blank" :rel "noopener"} link]
                              full)
                       code [:code code]
                       bold (into [:strong] (inline bold))
                       italic (into [:em] (inline italic))
                       underscore (into [:em] (inline underscore)))]
        (recur (subs remaining (+ index (count full)))
               (cond-> nodes (seq prefix) (conj prefix) true (conj node))))
      (cond-> nodes (seq remaining) (conj remaining)))))

(def ^:private token-pattern
  #"\"(?:\\.|[^\"\\])*\"|'(?:\\.|[^'\\])*'|;[^\n]*|//[^\n]*|#[^\n]*|:[A-Za-z_][\w?!./-]*|\b\d+(?:\.\d+)?\b")

(def ^:private gherkin-pattern
  #"(?ms)\"\"\".*?\"\"\"|^[ \t]*#[^\n]*|^[ \t]*(?:Scenario Outline:|Scenario Template:|Feature:|Rule:|Background:|Scenario:|Example:|Examples:|Scenarios:|Given\b|When\b|Then\b|And\b|But\b|\*(?=\s|$))|\"(?:\\.|[^\"\\])*\"|@[\w-]+|<[^>\n]+>|\|")

(defn- gherkin? [text language]
  (or (contains? #{"gherkin" "feature" "cucumber"} language)
      (and (empty? language)
           (when-let [line (first (remove str/blank? (str/split-lines text)))]
             (re-find #"^\s*(?:Feature:|Scenario:|Background:|Rule:|@[\w-]+)" line)))))

(defn- gherkin-highlight [text]
  (loop [remaining text nodes []]
    (if-let [token (re-find gherkin-pattern remaining)]
      (let [index (str/index-of remaining token)
            prefix (subs remaining 0 index)
            trimmed (str/triml token)
            kind (cond (str/starts-with? trimmed "#") :span.tok-comment
                       (= "|" token) :span.tok-comment
                       (str/starts-with? token "\"") :span.tok-string
                       (or (str/starts-with? token "@") (str/starts-with? token "<")) :span.tok-number
                       :else :span.tok-keyword)]
        (recur (subs remaining (+ index (count token)))
               (cond-> nodes (seq prefix) (conj prefix) true (conj [kind token]))))
      (cond-> nodes (seq remaining) (conj remaining)))))

(defn highlight [text language]
  (let [language (str/lower-case (or language ""))]
    (if (gherkin? text language)
      (gherkin-highlight text)
      (if-not (contains? #{"clojure" "clj" "cljs" "cljc" "js" "javascript" "json" "python" "py" "sh" "bash"} language)
        [text]
        (loop [remaining text nodes []]
      (if-let [token (re-find token-pattern remaining)]
        (let [index (str/index-of remaining token)
              prefix (subs remaining 0 index)
              kind (cond (#{\" \' } (first token)) :span.tok-string
                         (or (str/starts-with? token ";") (str/starts-with? token "//")
                             (str/starts-with? token "#")) :span.tok-comment
                         (str/starts-with? token ":") :span.tok-keyword
                         :else :span.tok-number)]
          (recur (subs remaining (+ index (count token)))
                 (cond-> nodes (seq prefix) (conj prefix) true (conj [kind token]))))
        (cond-> nodes (seq remaining) (conj remaining))))))))

(defn- paragraph [lines]
  (into [:p] (inline (str/join " " lines))))

(defn render [text]
  (let [lines (str/split (or text "") #"\r?\n" -1)]
    (loop [lines lines result [] paragraph-lines []]
      (if (empty? lines)
        (cond-> result (seq paragraph-lines) (conj (paragraph paragraph-lines)))
        (let [line (first lines)
              flush (cond-> result (seq paragraph-lines) (conj (paragraph paragraph-lines)))
              heading (re-matches #"^(#{1,6})\s+(.+)$" line)]
          (cond
            (str/starts-with? line "```")
            (let [language (str/trim (subs line 3))
                  [code tail] (split-with #(not (str/starts-with? % "```")) (rest lines))
                  tail (if (seq tail) (rest tail) tail)
                  content (str/join "\n" code)]
              (recur tail (conj flush [:div.code-block
                                 [:button.copy-code {:type "button" :aria-label "Copy code" :on {:click [[:code/copy]]}}
                                  [:svg.copy-icon {:aria-hidden "true" :viewBox "0 0 24 24"} [:path {:d "M8 4h12v15H8zM4 8H2v13h14v-2" :fill "none" :stroke "currentColor" :stroke-width "2"}]] [:span.sr-only "Copy"]]
                                 (into [:pre] [(into [:code] (highlight content language))])]) []))
            heading (recur (rest lines) (conj flush (into [(keyword (str "h" (count (second heading))))]
                                                         (inline (nth heading 2)))) [])
            (re-matches #"^\s*[-*+]\s+.+" line)
            (let [[items tail] (split-with #(re-matches #"^\s*[-*+]\s+.+" %) lines)]
              (recur tail (conj flush (into [:ul] (map #(into [:li] (inline (str/replace % #"^\s*[-*+]\s+" ""))) items))) []))
            (re-matches #"^\s*\d+\.\s+.+" line)
            (let [[items tail] (split-with #(re-matches #"^\s*\d+\.\s+.+" %) lines)]
              (recur tail (conj flush (into [:ol] (map #(into [:li] (inline (str/replace % #"^\s*\d+\.\s+" ""))) items))) []))
            (str/starts-with? line "> ")
            (let [[items tail] (split-with #(str/starts-with? % "> ") lines)]
              (recur tail (conj flush (into [:blockquote] (inline (str/join " " (map #(subs % 2) items))))) []))
            (str/blank? line) (recur (rest lines) flush [])
            :else (recur (rest lines) result (conj paragraph-lines line))))))))
