(ns isaac.lido.widgets.about
  "Lido's built-in example widget. It proves the widget berth end to end and
   shows the shape every widget follows: register! an id, a title and a
   render function from page state to hiccup."
  (:require [isaac.lido.ui.widgets :as widgets]))

(widgets/register! :lido/about
  {:title  "About Lido"
   :render (fn [{:keys [sessions]}]
             [:p "Widgets appear here. " (count sessions) " sessions open."])})
