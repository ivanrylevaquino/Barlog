import { Link, useLocation } from 'react-router-dom';
import Logo from '../components/Logo.jsx';
import { useAuth } from '../auth.jsx';

// Shown for any URL the app does not know, signed in or not.
export default function NotFound() {
  const { pathname } = useLocation();
  const { user } = useAuth();
  return (
    <main className="not-found">
      <div className="card not-found-card">
        <Logo size={44} />
        <p className="not-found-code">404</p>
        <h1>Page not found</h1>
        <p className="muted">
          There is nothing at <code>{pathname}</code>. The link may be old or mistyped.
        </p>
        <Link className="btn primary" to={user ? '/' : '/login'}>
          {user ? 'Back to dashboard' : 'Go to sign in'}
        </Link>
      </div>
    </main>
  );
}
