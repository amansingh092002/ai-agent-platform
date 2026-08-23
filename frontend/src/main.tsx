import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import './index.css'
import App from './App'
import { AuthProvider } from './context/AuthContext'
import { OrganizationsProvider } from './context/OrganizationsContext'

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <BrowserRouter>
      <AuthProvider>
        <OrganizationsProvider>
          <App />
        </OrganizationsProvider>
      </AuthProvider>
    </BrowserRouter>
  </StrictMode>,
)
