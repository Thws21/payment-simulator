import React from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter } from "react-router";
import App from "./App";
import { SessionProvider } from "./shared/auth/SessionContext";
import "./shared/styles/app.css";

createRoot(document.getElementById("root")).render(
  <BrowserRouter><SessionProvider><App /></SessionProvider></BrowserRouter>,
);
