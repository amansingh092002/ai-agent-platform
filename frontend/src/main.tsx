import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import './index.css'
import App from './App'
import { AuthProvider } from './context/AuthContext'
import { OrganizationsProvider } from './context/OrganizationsContext'
import { ToastProvider } from './components/ui/Toast'

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <BrowserRouter>
      <AuthProvider>
        <OrganizationsProvider>
          <ToastProvider>
            <App />
          </ToastProvider>
        </OrganizationsProvider>
      </AuthProvider>
    </BrowserRouter>
  </StrictMode>,
)
