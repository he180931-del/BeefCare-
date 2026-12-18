import ReactDOM from 'react-dom/client'
import { AppProviders } from './providers/AppProviders'
import AppRoutes from './routes/AppRoutes'
import { preloadRoute } from './routes/routePreload'
import './styles/index.css'

// Start downloading the current route chunk in parallel with initial session verification.
if (typeof window !== 'undefined') preloadRoute(window.location.pathname)

const root = document.getElementById('root')
if (!root) throw new Error('Missing #root element')
ReactDOM.createRoot(root).render(
  <AppProviders><AppRoutes /></AppProviders>,
)
