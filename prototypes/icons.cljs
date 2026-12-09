(ns lido.proto.icons
  "Every icon Lido draws, at the sizes it uses. SVG icons come from the real
   views; text glyphs are characters Lido still uses as icons."
  (:require [isaac.lido.ui.views]))

(def ^:private icon #'isaac.lido.ui.views/icon)

(defn- stroke [& children]
  (into [:svg {:viewBox "0 0 24 24" :aria-hidden "true" :fill "none" :stroke "currentColor" :stroke-width "2"
               :stroke-linecap "round" :stroke-linejoin "round"}] children))

(def svgs
  ;; [name svg where]
  [["plus" (icon :plus) "Sidebar header and rail: new session"]
   ["search" (icon :search) "Sidebar header and rail: search sessions"]
   ["grid" (icon :grid) "Sidebar header and rail: layout menu"]
   ["sidebar" (icon :sidebar) "Sidebar header: fold to the rail; rail: show sessions"]
   ["account" (icon :account) "Sidebar foot and rail: account menu"]
   ["copy" (stroke [:path {:d "M8 4h12v15H8zM4 8H2v13h14v-2"}]) "Code blocks and tool results: copy"]
   ["copied" (stroke [:path {:d "M4 12l5 5L20 6"}]) "Code blocks: shown for 1.5s after copying"]
   ["moon" [:svg {:viewBox "0 0 24 24" :aria-hidden "true"} [:path {:d "M20.5 14.5A8.5 8.5 0 1 1 9.5 3.5a6.5 6.5 0 0 0 11 11z" :style {:fill "currentColor" :stroke "none"}}]] "Home greeting, evening and night"]
   ["sun" [:svg {:viewBox "0 0 24 24" :aria-hidden "true"} [:circle {:cx "12" :cy "12" :r "7" :style {:fill "currentColor" :stroke "none"}}]] "Home greeting, daytime"]])

(def glyphs
  ;; [glyph name where]
  [["☰" "menu" "Phone: open the sessions drawer"]
   ["×" "close" "Pane close, settings close, search close"]
   ["▸ ▾" "chevrons" "Crew rows (closed, open); tool-call runs"]
   ["✓" "succeeded" "Tool calls that succeeded"]
   ["✗" "failed" "Tool calls that failed"]
   ["➤" "send" "Phone composer: send"]
   ["↓" "down" "\"New messages\" button"]])

(def sizes [16 20 24 32])

(defn page []
  [:div.proto-icons
   [:header.proto-page-header [:h1 "Icons"]
    [:p.proto-lede "Every icon Lido draws, at 16, 20, 24 and 32 px, in the accent and body colors. The SVGs are hand-drawn on a 24-unit grid (views.cljc). The text glyphs below are characters standing in for icons; they render in whatever font is around them."]]
   [:h2.proto-section-title "SVG icons"]
   [:div.icon-grid
    (for [[name svg where] svgs]
      [:figure.icon-card {:replicant/key name}
       [:div.icon-sizes
        (for [px sizes]
          [:span.icon-sample {:replicant/key px :style {:width (str px "px") :height (str px "px")}} svg])
        [:span.icon-sample.ink {:style {:width "24px" :height "24px"}} svg]]
       [:figcaption [:strong name] [:span where]]])]
   [:h2.proto-section-title "Text glyphs (not SVG)"]
   [:div.icon-grid
    (for [[glyph name where] glyphs]
      [:figure.icon-card {:replicant/key name}
       [:div.icon-sizes
        (for [px sizes] [:span.glyph-sample {:replicant/key px :style {:font-size (str px "px")}} glyph])]
       [:figcaption [:strong name] [:span where]]])]
   [:h2.proto-section-title "App icons"]
   [:div.icon-grid
    [:figure.icon-card [:div.icon-sizes [:img {:src "/lido/public/icons/isaac-64.png" :width 16 :height 16 :alt ""}]
                        [:img {:src "/lido/public/icons/isaac-64.png" :width 32 :height 32 :alt ""}]
                        [:img {:src "/lido/public/icons/isaac-64.png" :width 64 :height 64 :alt ""}]]
     [:figcaption [:strong "favicon"] [:span "isaac-64.png: the browser tab"]]]
    [:figure.icon-card [:div.icon-sizes [:img {:src "/lido/public/icons/isaac-touch-180.png" :width 90 :height 90 :alt ""}]]
     [:figcaption [:strong "home screen"] [:span "isaac-touch-180.png: iPhone and iPad home screen"]]]]])
