import React from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter } from 'react-router';
import { UiPreferences } from './shared/preferences/UiPreferences.jsx';
import { SessionProvider } from './shared/auth/SessionContext.jsx';
import { AppRoutes } from './App.jsx';
import '@fontsource-variable/roboto';
import './shared/styles/app.css';
createRoot(document.getElementById('root')).render(<React.StrictMode><UiPreferences><SessionProvider><BrowserRouter><AppRoutes /></BrowserRouter></SessionProvider></UiPreferences></React.StrictMode>);
