import { useEffect, useState } from 'react';
import type { FormEvent } from 'react';
import { apiFetch as fetch, ApiError, readJson, userErrorMessage } from './api';

export type AuthMode = 'login' | 'signup' | 'forgot' | 'reset';
export type AuthUser = { id: string; fullName: string; email: string };

export default function AuthPage({
  mode, onMode, onAuthenticated, initialError = '',
}: {
  mode: AuthMode;
  onMode: (mode: AuthMode) => void;
  onAuthenticated: (user: AuthUser) => void;
  initialError?: string;
}) {
  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [resetToken, setResetToken] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [success, setSuccess] = useState('');
  const [showPassword, setShowPassword] = useState(false);

  useEffect(() => {
    if (mode === 'reset') {
      const token = new URLSearchParams(window.location.search).get('token') ?? '';
      setResetToken(token);
    }
    setError(initialError);
    setFieldErrors({});
    setSuccess('');
  }, [initialError, mode]);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError('');
    setFieldErrors({});
    setSuccess('');
    if ((mode === 'signup' || mode === 'reset') && password !== confirmPassword) {
      setError('Passwords do not match.');
      setFieldErrors({ confirmPassword: 'Passwords do not match.' });
      return;
    }
    if ((mode === 'signup' || mode === 'reset') && (password.length < 8
      || !/[A-Z]/.test(password) || !/[a-z]/.test(password) || !/\d/.test(password))) {
      setError('Password must be at least 8 characters and include uppercase, lowercase, and a number.');
      setFieldErrors({ password: 'Use at least 8 characters with uppercase, lowercase, and a number.' });
      return;
    }
    if (mode === 'reset' && !resetToken) {
      setError('The reset link is missing a valid token. Request a new reset link.');
      return;
    }
    setBusy(true);
    try {
      if (mode === 'signup') {
        await readJson<AuthUser>(await fetch('/api/auth/signup', {
          method: 'POST', headers: { 'Content-Type': 'application/json' },
          credentials: 'include',
          body: JSON.stringify({ fullName, email, password, confirmPassword }),
        }));
        setSuccess('Account created. You can now log in.');
        setPassword('');
        setConfirmPassword('');
      } else if (mode === 'login') {
        const user = await readJson<AuthUser>(await fetch('/api/auth/login', {
          method: 'POST', headers: { 'Content-Type': 'application/json' },
          credentials: 'include',
          body: JSON.stringify({ email, password }),
        }));
        onAuthenticated(user);
      } else if (mode === 'forgot') {
        await readJson(await fetch('/api/auth/forgot-password', {
          method: 'POST', headers: { 'Content-Type': 'application/json' },
          credentials: 'include',
          body: JSON.stringify({ email }),
        }));
        setSuccess('If the email is registered, a reset link will be sent.');
      } else {
        await readJson(await fetch('/api/auth/reset-password', {
          method: 'POST', headers: { 'Content-Type': 'application/json' },
          credentials: 'include',
          body: JSON.stringify({ token: resetToken, password, confirmPassword }),
        }));
        setSuccess('Password updated successfully. You can now log in.');
        setPassword('');
        setConfirmPassword('');
      }
    } catch (submitError) {
      setError(userErrorMessage(submitError, 'The request could not be completed.'));
      setFieldErrors(submitError instanceof ApiError ? submitError.fieldErrors : {});
    } finally {
      setBusy(false);
    }
  }

  const title = mode === 'login' ? 'Welcome back'
    : mode === 'signup' ? 'Create your account'
      : mode === 'forgot' ? 'Reset your password'
        : 'Choose a new password';

  return (
    <main className="auth-page">
      <aside className="auth-story">
        <div className="brand-mark auth-brand"><span className="brand-symbol">F</span><span>FounderReach</span></div>
        <div className="auth-story-copy"><p className="eyebrow">Purposeful outreach</p><h2>Build better founder conversations.</h2><p>Use your experience, source-backed founder context, and thoughtful drafts to make every introduction more relevant.</p></div>
      </aside>
      <section className="auth-panel">
        <div className="auth-form-wrap">
        <p className="auth-kicker">{mode === 'signup' ? 'New account' : mode === 'forgot' ? 'Account recovery' : mode === 'reset' ? 'Account recovery' : 'Welcome back'}</p>
        <h1>{title}</h1>
        {error && <p role="alert" className="mt-5 rounded-xl bg-red-50 p-3 text-sm text-red-800">{error}</p>}
        {success && <p role="status" className="mt-5 rounded-xl bg-[#edf6ee] p-3 text-sm text-[#315b3e]">{success}</p>}
        <form className="mt-6 space-y-4" onSubmit={submit}>
          {mode === 'signup' && <label className="block text-sm font-semibold">Full name<input className="form-input mt-1" value={fullName} onChange={(event) => setFullName(event.target.value)} required maxLength={160} />{fieldErrors.fullName && <span className="mt-1 block text-xs font-normal text-red-800">{fieldErrors.fullName}</span>}</label>}
          {(mode === 'login' || mode === 'signup' || mode === 'forgot') && <label className="block text-sm font-semibold">Email address<input className="form-input mt-1" type="email" value={email} onChange={(event) => setEmail(event.target.value)} required maxLength={320} />{fieldErrors.email && <span className="mt-1 block text-xs font-normal text-red-800">{fieldErrors.email}</span>}</label>}
          {(mode === 'login' || mode === 'signup' || mode === 'reset') && <label className="block text-sm font-semibold">{mode === 'reset' ? 'New password' : 'Password'}<div className="password-field"><input className="form-input mt-1" type={showPassword ? 'text' : 'password'} value={password} onChange={(event) => setPassword(event.target.value)} required minLength={8} maxLength={128} /><button type="button" onClick={() => setShowPassword((shown) => !shown)} aria-label={showPassword ? 'Hide password' : 'Show password'}>{showPassword ? 'Hide' : 'Show'}</button></div>{fieldErrors.password && <span className="mt-1 block text-xs font-normal text-red-800">{fieldErrors.password}</span>}</label>}
          {(mode === 'signup' || mode === 'reset') && <label className="block text-sm font-semibold">Confirm password<input className="form-input mt-1" type={showPassword ? 'text' : 'password'} value={confirmPassword} onChange={(event) => setConfirmPassword(event.target.value)} required minLength={8} maxLength={128} />{fieldErrors.confirmPassword && <span className="mt-1 block text-xs font-normal text-red-800">{fieldErrors.confirmPassword}</span>}</label>}
          <button disabled={busy} className="w-full rounded-xl bg-[#245d42] px-4 py-3 font-semibold text-white disabled:opacity-60">
            {busy ? 'Please wait…' : mode === 'login' ? 'Log in' : mode === 'signup' ? 'Create account' : mode === 'forgot' ? 'Send reset link' : 'Reset password'}
          </button>
        </form>
        <div className="mt-5 flex flex-wrap justify-between gap-3 text-sm font-semibold text-[#46705a]">
          {mode !== 'login' && <button onClick={() => onMode('login')}>Back to login</button>}
          {mode === 'login' && <button onClick={() => onMode('forgot')}>Forgot password?</button>}
          {mode === 'login' && <button onClick={() => onMode('signup')}>Create account</button>}
          {(mode === 'signup' || mode === 'forgot') && <button onClick={() => onMode('login')}>Log in</button>}
          {mode === 'reset' && success && <button onClick={() => onMode('login')}>Go to login</button>}
        </div>
        </div>
      </section>
    </main>
  );
}
