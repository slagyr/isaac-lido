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

(defn- table-cells [line]
  (let [line (str/trim line)
        line (if (str/starts-with? line "|") (subs line 1) line)
        line (if (re-find #"(?<!\\)\|$" line) (subs line 0 (dec (count line))) line)]
    (loop [chars (seq line) cell "" cells []]
      (if-let [c (first chars)]
        (cond
          (and (= c \\) (= \| (second chars))) (recur (nnext chars) (str cell "|") cells)
          (= c \|) (recur (next chars) "" (conj cells (str/trim cell)))
          :else (recur (next chars) (str cell c) cells))
        (conj cells (str/trim cell))))))

(defn- table-alignments [header delimiter]
  (let [head (table-cells header)
        markers (table-cells delimiter)]
    (when (and (> (count head) 1) (= (count head) (count markers))
               (every? #(re-matches #":?-{3,}:?" %) markers))
      (mapv (fn [marker]
              (cond
                (and (str/starts-with? marker ":") (str/ends-with? marker ":")) :align-center
                (str/ends-with? marker ":") :align-right
                (str/starts-with? marker ":") :align-left
                :else nil)) markers))))

(defn- table-row [tag alignments cells]
  (into [:tr]
        (map-indexed (fn [index alignment]
                       (into [(if alignment (keyword (str (name tag) "." (name alignment))) tag)]
                             (let [text (get cells index "")]
                               (if (empty? text) [""] (inline text))))) alignments)))

(defn- table [header alignments rows]
  [:div.table-scroll
   [:table
    [:thead (table-row :th alignments (table-cells header))]
    (into [:tbody] (map #(table-row :td alignments (table-cells %)) rows))]])

(defn- table-body-line? [line]
  (and (not (str/blank? line))
       (not (re-find #"^(?:```|#{1,6}\s|\s*[-*+]\s|\s*\d+\.\s|> )" line))))

(defn- code-block [content language]
  [:div.code-block
   [:button.copy-code {:type "button" :aria-label "Copy code" :on {:click [[:code/copy]]}}
    [:svg.copy-icon {:aria-hidden "true" :viewBox "0 0 24 24"} [:path {:d "M8 4h12v15H8zM4 8H2v13h14v-2" :fill "none" :stroke "currentColor" :stroke-width "2"}]] [:span.sr-only "Copy"]]
   [:pre (into [:code] (highlight content language))]])

(defn- list-marker [line]
  (when-let [[_ indent marker text] (and line (re-matches #"^( *)([-*+]|\d+\.) +(.*)$" line))]
    {:indent (count indent) :content-indent (+ (count indent) (count marker) 1)
     :type (if (re-matches #"\d+\." marker) :ol :ul) :text text}))

(defn- indented? [line indent]
  (and (not (str/blank? line))
       (>= (count (re-find #"^ *" line)) indent)))

(defn- item-tail [lines content-indent]
  (loop [remaining lines collected []]
    (let [line (first remaining)]
      (cond
        (nil? line) [collected remaining]
        (str/blank? line)
        (if (indented? (first (drop-while str/blank? remaining)) content-indent)
          (recur (rest remaining) (conj collected ""))
          [collected remaining])
        (indented? line content-indent)
        (recur (rest remaining) (conj collected (subs line content-indent)))
        :else [collected remaining]))))

(declare render)

(defn- markdown-list [lines]
  (let [{:keys [indent type]} (list-marker (first lines))]
    (loop [remaining lines items []]
      (let [marker (list-marker (first remaining))]
        (if (and marker (= indent (:indent marker)) (= type (:type marker)))
          (let [[tail next-lines] (item-tail (rest remaining) (:content-indent marker))
                children (if (seq tail) (render (str/join "\n" tail)) [])
                item (into (into [:li] (inline (:text marker))) children)]
            (recur next-lines (conj items item)))
          [(into [type] items) remaining])))))

(defn render [text]
  (let [lines (str/split (or text "") #"\r?\n" -1)]
    (loop [lines lines result [] paragraph-lines []]
      (if (empty? lines)
        (cond-> result (seq paragraph-lines) (conj (paragraph paragraph-lines)))
        (let [line (first lines)
              flush (cond-> result (seq paragraph-lines) (conj (paragraph paragraph-lines)))
              heading (re-matches #"^(#{1,6})\s+(.+)$" line)]
          (cond
            (and (second lines) (table-alignments line (second lines)))
            (let [alignments (table-alignments line (second lines))
                  [rows tail] (split-with table-body-line? (drop 2 lines))]
              (recur tail (conj flush (table line alignments rows)) []))
            (str/starts-with? line "```")
            (let [language (str/trim (subs line 3))
                  [code tail] (split-with #(not (str/starts-with? % "```")) (rest lines))
                  tail (if (seq tail) (rest tail) tail)
                  content (str/join "\n" code)]
              (recur tail (conj flush (code-block content language)) []))
            heading (recur (rest lines) (conj flush (into [(keyword (str "h" (count (second heading))))]
                                                         (inline (nth heading 2)))) [])
            (list-marker line)
            (let [[list tail] (markdown-list lines)]
              (recur tail (conj flush list) []))
            (str/starts-with? line "> ")
            (let [[items tail] (split-with #(str/starts-with? % "> ") lines)]
              (recur tail (conj flush (into [:blockquote] (inline (str/join " " (map #(subs % 2) items))))) []))
            (str/blank? line) (recur (rest lines) flush [])
            :else (recur (rest lines) result (conj paragraph-lines line))))))))

(defn- fence-content
  "Code block for what's between two fences; a lone first word is the language."
  [content]
  (let [[_ language code] (re-matches #"([\w+#.-]*)[ \t]*\r?\n([\s\S]*)" content)]
    (code-block (str/replace (or code content) #"\r?\n[ \t]*$" "") (or language ""))))

(defn fenced-text
  "The reader's own words, as typed, with only their ``` fences turned into code blocks.
   A fence nobody closed runs to the end, but only when it starts a line."
  [text]
  (let [text (or text "")]
    (loop [from 0 search 0 parts []]
      (let [open (str/index-of text "```" search)
            before (when open (subs text from open))
            close (when open (str/index-of text "```" (+ open 3)))
            starts-line? (when open (re-find #"(?:^|\n)[ \t]*$" (subs text 0 open)))
            content (when (or close starts-line?) (subs text (+ open 3) (or close (count text))))]
        (cond
          (nil? content)
          (let [tail (subs text from)]
            (if (and (seq parts) (str/blank? tail)) parts (conj parts tail)))

          (str/blank? content)
          (if close (recur from (+ close 3) parts) (conj parts (subs text from)))

          :else
          (let [parts (cond-> parts (not (str/blank? before)) (conj (str/trimr before)))
                parts (conj parts (fence-content content))
                ;; The block already breaks the line; don't show the typed break as a gap.
                tail (if close (str/replace (subs text (+ close 3)) #"^(?:[ \t]*\r?\n)+|^[ \t]+" "") "")
                next-from (- (count text) (count tail))]
            (if (str/blank? tail) parts (recur next-from next-from parts))))))))
