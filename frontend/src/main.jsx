import React from "react";
import ReactDOM from "react-dom/client";
import App from "./App";
import "./styles.css";
import "./styles/sharedControls.css";
import "./styles/appCore.css";
import { installDatePickerEnhancer } from "./utils/datePickerEnhancer";
import { installUiRouteModeFetchInterceptor } from "./utils/uiRouteMode";

installUiRouteModeFetchInterceptor();
installDatePickerEnhancer();

ReactDOM.createRoot(document.getElementById("root")).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>,
);
