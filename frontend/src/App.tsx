import { useEffect, useRef, useState } from 'react';
import DiscoverPage from './DiscoverPage';
import ProfilePage from './ProfilePage';
import WorkspacePage from './WorkspacePage';
import type { WorkspaceTab } from './WorkspacePage';
import type { CandidateProfile } from './types';
import AuthPage from './AuthPage';
import type { AuthMode, AuthUser } from './AuthPage';
import { apiFetch as fetch, readJson, userErrorMessage } from './api';

type View = 'home' | 'profile' | 'discover' | 'workspace' | 'auth';

const journeySteps = [
  {
    number: '01',
    category: 'PROFILE BUILDING',
    title: 'Build your profile',
    copy: 'Review resume-derived skills, experience, and education before they shape matching.',
  },
  {
    number: '02',
    category: 'FOUNDER DISCOVERY',
    title: 'Discover relevant founders',
    copy: 'Filter curated founders against your background and areas of interest.',
  },
  {
    number: '03',
    category: 'SOURCE REVIEW',
    title: 'Review founder evidence',
    copy: 'Inspect founder details alongside the source references that support them.',
  },
  {
    number: '04',
    category: 'PERSONALISED OUTREACH',
    title: 'Prepare personalised outreach',
    copy: 'Edit an introduction grounded in reviewed founder and company context.',
  },
  {
    number: '05',
    category: 'CONVERSATION TRACKING',
    title: 'Track conversations',
    copy: 'Keep saved founders, outreach status, activity, and follow-ups organised.',
  },
];

function JourneyArtwork({ index, instance }: { index: number; instance: string }) {
  const prefix = `workflow-${instance}-${index}`;

  return (
    <svg className="journey-artwork" viewBox="0 0 640 640" role="presentation" focusable="false">
      <defs>
        <linearGradient id={`${prefix}-ground`} x1="0" y1="0" x2="1" y2="1">
          <stop stopColor="#0d2119" />
          <stop offset=".52" stopColor="#173a2b" />
          <stop offset="1" stopColor="#0b1c15" />
        </linearGradient>
        <radialGradient id={`${prefix}-light`} cx=".78" cy=".2" r=".72">
          <stop stopColor="#77966d" stopOpacity=".34" />
          <stop offset="1" stopColor="#77966d" stopOpacity="0" />
        </radialGradient>
        <linearGradient id={`${prefix}-paper`} x1="0" y1="0" x2=".95" y2="1">
          <stop stopColor="#fbfbf3" />
          <stop offset="1" stopColor="#dce6d7" />
        </linearGradient>
        <filter id={`${prefix}-shadow`} x="-.3" y="-.2" width="1.7" height="1.6">
          <feGaussianBlur in="SourceAlpha" stdDeviation="13" />
          <feOffset dy="16" />
          <feComponentTransfer><feFuncA type="linear" slope=".28" /></feComponentTransfer>
          <feMerge><feMergeNode /><feMergeNode in="SourceGraphic" /></feMerge>
        </filter>
      </defs>
      <rect width="640" height="640" fill={`url(#${prefix}-ground)`} />
      <rect width="640" height="640" fill={`url(#${prefix}-light)`} />
      <path d="M0 476C112 424 176 466 278 432s220-38 362 7v201H0Z" fill="#204332" opacity=".66" />
      <path d="M0 532c132-38 201 29 340-12s212-17 300 9v111H0Z" fill="#0b2018" opacity=".75" />
      <path d="M30 145c134-102 339-98 532-12" fill="none" stroke="#bfd0ad" strokeOpacity=".12" />
      <path d="M58 526c132 22 367 18 526-54" fill="none" stroke="#b3c99e" strokeOpacity=".12" />
      {index === 0 && <g>
        <ellipse cx="333" cy="556" rx="206" ry="28" fill="#07150f" opacity=".4" />
        <g transform="rotate(-5 322 318)" filter={`url(#${prefix}-shadow)`}>
          <rect x="139" y="82" width="342" height="480" rx="12" fill="#9cb38e" />
          <rect x="161" y="61" width="342" height="480" rx="12" fill={`url(#${prefix}-paper)`} />
          <text x="190" y="101" fill="#55725d" fontSize="11" fontWeight="700" letterSpacing="2.4" fontFamily="Inter, sans-serif">PROFILE</text>
          <circle cx="228" cy="164" r="31" fill="#b9c9ae" />
          <path d="M180 235c5-32 23-49 48-49s43 17 48 49v10h-96Z" fill="#42694f" />
          <path d="M200 157c4-20 17-31 31-31 17 0 29 12 31 31-8-7-17-10-31-10-11 0-22 4-31 10Z" fill="#253e30" />
          <rect x="289" y="139" width="165" height="10" rx="5" fill="#385a43" opacity=".86" />
          <rect x="289" y="160" width="133" height="7" rx="3.5" fill="#819680" opacity=".55" />
          <rect x="289" y="177" width="148" height="7" rx="3.5" fill="#819680" opacity=".34" />
          <path d="M190 271h282" stroke="#c6d3c1" />
          <text x="190" y="301" fill="#54725a" fontSize="10" fontWeight="700" letterSpacing="1.8" fontFamily="Inter, sans-serif">SKILLS</text>
          <rect x="190" y="316" width="78" height="23" rx="11.5" fill="#e1eadc" />
          <rect x="276" y="316" width="92" height="23" rx="11.5" fill="#e1eadc" />
          <rect x="376" y="316" width="72" height="23" rx="11.5" fill="#e1eadc" />
          <path d="M190 365h282" stroke="#c6d3c1" />
          <text x="190" y="393" fill="#54725a" fontSize="10" fontWeight="700" letterSpacing="1.8" fontFamily="Inter, sans-serif">EXPERIENCE</text>
          <circle cx="197" cy="416" r="4" fill="#668a68" />
          <rect x="211" y="412" width="156" height="7" rx="3.5" fill="#708773" opacity=".72" />
          <rect x="211" y="428" width="225" height="6" rx="3" fill="#a0aea0" opacity=".68" />
          <path d="M190 454h282" stroke="#c6d3c1" />
          <text x="190" y="482" fill="#54725a" fontSize="10" fontWeight="700" letterSpacing="1.8" fontFamily="Inter, sans-serif">EDUCATION</text>
          <circle cx="197" cy="505" r="4" fill="#668a68" />
          <rect x="211" y="501" width="136" height="7" rx="3.5" fill="#708773" opacity=".72" />
          <rect x="211" y="517" width="198" height="6" rx="3" fill="#a0aea0" opacity=".68" />
        </g>
        <path d="M520 197c26 21 41 52 43 88" fill="none" stroke="#bdd0a8" strokeOpacity=".58" strokeWidth="2" />
        <circle cx="560" cy="295" r="5" fill="#bdd0a8" />
      </g>}
      {index === 1 && <g>
        <circle cx="320" cy="322" r="188" fill="none" stroke="#c4d5b3" strokeOpacity=".11" />
        <circle cx="320" cy="322" r="133" fill="none" stroke="#c4d5b3" strokeOpacity=".16" strokeDasharray="3 9" />
        <g fill="none" stroke="#a9c394" strokeOpacity=".58" strokeWidth="1.5">
          <path d="M320 322 152 177M320 322 492 164M320 322 135 456M320 322 495 469" />
          <path d="M152 177 492 164M135 456 495 469" strokeOpacity=".28" />
        </g>
        <g filter={`url(#${prefix}-shadow)`}>
          <circle cx="320" cy="322" r="93" fill="#dfe8d8" />
          <circle cx="320" cy="300" r="29" fill="#7b9873" />
          <path d="M263 383c7-41 27-62 57-62s50 21 57 62" fill="#315c40" />
          <circle cx="320" cy="322" r="104" fill="none" stroke="#aec49a" strokeOpacity=".72" strokeWidth="2" />
        </g>
        {[{x:152,y:177,r:48},{x:492,y:164,r:43},{x:135,y:456,r:42},{x:495,y:469,r:50}].map((node) => <g key={`${node.x}-${node.y}`}>
          <circle cx={node.x} cy={node.y} r={node.r+10} fill="#b6ce9d" opacity=".08" />
          <circle cx={node.x} cy={node.y} r={node.r} fill="#1b3c2c" stroke="#95b286" strokeWidth="2" />
          <circle cx={node.x} cy={node.y-9} r="11" fill="#a3b996" />
          <path d={`M${node.x-21} ${node.y+24}c3-17 10-25 21-25s18 8 21 25`} fill="#719171" />
          <circle cx={node.x+node.r-3} cy={node.y-node.r+3} r="6" fill="#d7e5bc" />
        </g>)}
        <text x="320" y="467" fill="#d9e5d1" textAnchor="middle" fontSize="10" fontWeight="700" letterSpacing="2.2" fontFamily="Inter, sans-serif">FOUNDER NETWORK</text>
        <circle cx="322" cy="142" r="4" fill="#c6d9ac" />
        <circle cx="244" cy="510" r="3" fill="#c6d9ac" opacity=".65" />
        <circle cx="407" cy="511" r="3" fill="#c6d9ac" opacity=".65" />
      </g>}
      {index === 2 && <g>
        <ellipse cx="338" cy="558" rx="205" ry="28" fill="#07150f" opacity=".4" />
        <g transform="rotate(5 312 316)" filter={`url(#${prefix}-shadow)`}>
          <rect x="174" y="74" width="326" height="492" rx="9" fill="#adc09e" />
          <rect x="151" y="53" width="326" height="492" rx="9" fill={`url(#${prefix}-paper)`} />
          <text x="184" y="94" fill="#54735b" fontSize="10" fontWeight="700" letterSpacing="2" fontFamily="Inter, sans-serif">SOURCE REVIEW</text>
          <path d="M184 111h258" stroke="#c5d2c0" />
          <rect x="184" y="133" width="209" height="8" rx="4" fill="#45674d" opacity=".78" />
          <rect x="184" y="151" width="256" height="6" rx="3" fill="#91a18f" opacity=".66" />
          <rect x="184" y="166" width="229" height="6" rx="3" fill="#91a18f" opacity=".44" />
          <text x="184" y="210" fill="#54735b" fontSize="9" fontWeight="700" letterSpacing="1.4" fontFamily="Inter, sans-serif">PROFILE FACT</text>
          <rect x="184" y="223" width="258" height="55" rx="7" fill="#e5ecdf" />
          <rect x="197" y="239" width="197" height="6" rx="3" fill="#839782" opacity=".76" />
          <rect x="197" y="253" width="165" height="6" rx="3" fill="#a0aea0" opacity=".72" />
          <text x="184" y="316" fill="#54735b" fontSize="9" fontWeight="700" letterSpacing="1.4" fontFamily="Inter, sans-serif">SUPPORTING EXCERPT</text>
          <rect x="184" y="329" width="258" height="91" rx="7" fill="#f3f5ed" stroke="#d7e1d3" />
          <rect x="198" y="346" width="225" height="6" rx="3" fill="#91a18f" opacity=".66" />
          <rect x="198" y="361" width="213" height="6" rx="3" fill="#91a18f" opacity=".66" />
          <rect x="194" y="376" width="197" height="14" rx="4" fill="#c7d7b6" opacity=".82" />
          <rect x="198" y="396" width="181" height="6" rx="3" fill="#91a18f" opacity=".55" />
          <path d="M184 444h258" stroke="#c5d2c0" />
          <text x="184" y="472" fill="#54735b" fontSize="9" fontWeight="700" letterSpacing="1.4" fontFamily="Inter, sans-serif">SOURCE REFERENCE</text>
          <circle cx="195" cy="499" r="8" fill="#668a68" />
          <path d="m191 499 3 3 6-7" fill="none" stroke="#f3f6eb" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" />
          <rect x="212" y="495" width="136" height="7" rx="3.5" fill="#54735b" opacity=".72" />
          <rect x="212" y="511" width="188" height="6" rx="3" fill="#9aa998" opacity=".62" />
        </g>
        <g transform="rotate(-8 464 222)">
          <rect x="432" y="163" width="115" height="120" rx="12" fill="#315a3f" stroke="#a7c194" strokeOpacity=".66" />
          <circle cx="489" cy="211" r="26" fill="#83a478" />
          <path d="m478 211 8 8 16-18" fill="none" stroke="#edf2e4" strokeWidth="4" strokeLinecap="round" strokeLinejoin="round" />
          <text x="489" y="257" fill="#e1ebd8" textAnchor="middle" fontSize="8" fontWeight="700" letterSpacing="1" fontFamily="Inter, sans-serif">REVIEWED</text>
        </g>
      </g>}
      {index === 3 && <g>
        <ellipse cx="330" cy="550" rx="218" ry="27" fill="#07150f" opacity=".4" />
        <path d="M79 426c78-93 164-116 263-75 63 26 132 28 214-10v145c-95 34-181 20-250-3-88-29-150-10-227 31Z" fill="#315b40" opacity=".66" />
        <g transform="rotate(-4 319 302)" filter={`url(#${prefix}-shadow)`}>
          <rect x="145" y="81" width="350" height="414" rx="11" fill={`url(#${prefix}-paper)`} />
          <text x="180" y="123" fill="#55745d" fontSize="10" fontWeight="700" letterSpacing="2" fontFamily="Inter, sans-serif">A PERSONAL NOTE</text>
          <path d="M180 143h280" stroke="#c9d5c4" />
          <text x="180" y="181" fill="#58735d" fontSize="9" fontWeight="700" letterSpacing="1.2" fontFamily="Inter, sans-serif">SUBJECT</text>
          <rect x="180" y="195" width="238" height="8" rx="4" fill="#496d51" opacity=".74" />
          <path d="M180 222h280" stroke="#d0dbcc" />
          <text x="180" y="253" fill="#58735d" fontSize="9" fontWeight="700" letterSpacing="1.2" fontFamily="Inter, sans-serif">MESSAGE</text>
          <rect x="180" y="270" width="274" height="7" rx="3.5" fill="#8d9e8d" opacity=".68" />
          <rect x="180" y="287" width="251" height="7" rx="3.5" fill="#8d9e8d" opacity=".56" />
          <rect x="180" y="304" width="268" height="7" rx="3.5" fill="#8d9e8d" opacity=".56" />
          <rect x="180" y="321" width="209" height="7" rx="3.5" fill="#8d9e8d" opacity=".45" />
          <rect x="180" y="356" width="272" height="64" rx="8" fill="#e3ebdc" />
          <circle cx="199" cy="379" r="5" fill="#78946d" />
          <rect x="213" y="376" width="206" height="6" rx="3" fill="#69836a" opacity=".76" />
          <rect x="213" y="392" width="179" height="6" rx="3" fill="#93a38f" opacity=".58" />
          <rect x="180" y="448" width="105" height="28" rx="14" fill="#24573d" />
          <text x="232" y="466" fill="#f1f3e8" textAnchor="middle" fontSize="8" fontWeight="700" letterSpacing="1" fontFamily="Inter, sans-serif">SAVE DRAFT</text>
        </g>
        <path d="M112 447 320 572l210-127" fill="#a7bc98" stroke="#d4dfca" strokeOpacity=".5" strokeWidth="2" />
        <path d="M112 447h418l-210 122Z" fill="#315a40" />
        <path d="M112 447 320 572l210-125" fill="none" stroke="#b7cba7" strokeOpacity=".7" strokeWidth="2" />
      </g>}
      {index === 4 && <g>
        <path d="M86 417c66-94 133-103 206-41 56 48 112 56 181 13 40-25 71-27 99-9v106c-56 22-109 13-162-18-58-34-96-31-145 8-61 49-121 51-179 19Z" fill="#234a35" opacity=".8" />
        <path d="M96 197c94-83 153-97 226-39 53 42 98 50 176 6" fill="none" stroke="#a9c292" strokeOpacity=".43" strokeWidth="2" strokeDasharray="5 9" />
        <path d="M96 197c92 80 159 84 225 20s121-72 177-53" fill="none" stroke="#a9c292" strokeOpacity=".3" strokeWidth="1.5" />
        <g filter={`url(#${prefix}-shadow)`}>
          <rect x="88" y="151" width="171" height="110" rx="15" fill="#e7eddf" />
          <path d="m127 261-8 27 33-27" fill="#e7eddf" />
          <circle cx="119" cy="190" r="7" fill="#7a9872" />
          <rect x="136" y="186" width="89" height="7" rx="3.5" fill="#55745d" opacity=".78" />
          <rect x="119" y="209" width="112" height="6" rx="3" fill="#9aaa94" opacity=".64" />
          <rect x="119" y="225" width="91" height="6" rx="3" fill="#9aaa94" opacity=".46" />

          <rect x="367" y="120" width="186" height="121" rx="15" fill="#dce7d4" />
          <path d="m504 241 10 27-35-27" fill="#dce7d4" />
          <circle cx="399" cy="162" r="7" fill="#6c8c68" />
          <rect x="416" y="158" width="103" height="7" rx="3.5" fill="#55745d" opacity=".78" />
          <rect x="399" y="181" width="128" height="6" rx="3" fill="#8ea18b" opacity=".64" />
          <rect x="399" y="197" width="98" height="6" rx="3" fill="#8ea18b" opacity=".46" />

          <rect x="238" y="344" width="195" height="129" rx="17" fill="#f4f5ec" stroke="#b9c9ae" />
          <circle cx="278" cy="387" r="15" fill="#a9be99" />
          <path d="M255 433c3-20 11-30 23-30s20 10 23 30" fill="#527651" />
          <rect x="316" y="376" width="91" height="7" rx="3.5" fill="#4a6d51" opacity=".8" />
          <rect x="316" y="394" width="78" height="6" rx="3" fill="#93a38f" opacity=".64" />
          <rect x="262" y="447" width="146" height="8" rx="4" fill="#e0e9d8" />
        </g>
        <g fill="#c5d7af" stroke="#153c29" strokeWidth="4">
          <circle cx="97" cy="197" r="11" />
          <circle cx="544" cy="187" r="11" />
          <circle cx="320" cy="315" r="12" />
          <circle cx="179" cy="474" r="10" />
          <circle cx="486" cy="440" r="10" />
        </g>
        <path d="M120 522h398" stroke="#9bb68a" strokeOpacity=".34" />
        <text x="320" y="552" fill="#dbe7d0" textAnchor="middle" fontSize="9" fontWeight="700" letterSpacing="2" fontFamily="Inter, sans-serif">RELATIONSHIPS, IN PROGRESS</text>
      </g>}
    </svg>
  );
}

function JourneyStory() {
  const storyRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const story = storyRef.current;
    if (!story) return;
    const steps = story.querySelectorAll<HTMLElement>('.journey-step');
    const visuals = story.querySelectorAll<HTMLElement>('.journey-artwork-slide');
    const mobileVisuals = story.querySelectorAll<HTMLElement>('.journey-mobile-artwork');
    const timelineProgress = story.querySelector<HTMLElement>('.journey-timeline-progress');
    const observer = new IntersectionObserver((entries) => {
      if (entries.length === 0) return;
      const viewportCenter = window.innerHeight / 2;
      let nextStep = -1;
      let nearestDistance = Number.POSITIVE_INFINITY;
      steps.forEach((step, index) => {
        const bounds = step.getBoundingClientRect();
        if (bounds.bottom <= viewportCenter * .84 || bounds.top >= viewportCenter * 1.16) return;
        const distance = Math.abs((bounds.top + bounds.bottom) / 2 - viewportCenter);
        if (distance < nearestDistance) {
          nextStep = index;
          nearestDistance = distance;
        }
      });
      if (nextStep < 0 || steps[nextStep].classList.contains('is-active')) return;
      const progress = nextStep / (steps.length - 1);
      steps.forEach((step, index) => {
        const isActive = index === nextStep;
        step.classList.toggle('is-active', isActive);
        if (isActive) step.setAttribute('aria-current', 'step');
        else step.removeAttribute('aria-current');
        visuals[index]?.classList.toggle('is-active', isActive);
        mobileVisuals[index]?.classList.toggle('is-active', isActive);
      });
      timelineProgress?.style.setProperty('transform', `scaleY(${progress})`);
    }, { rootMargin: '-42% 0px -42% 0px', threshold: 0 });
    steps.forEach((step) => observer.observe(step));
    return () => observer.disconnect();
  }, []);

  return (
    <div className="journey-story" ref={storyRef}>
      <div className="journey-visual-sticky" aria-hidden="true">
        <div className="journey-artwork-frame">
          {journeySteps.map((step, index) => <div className={index === 0 ? 'journey-artwork-slide is-active' : 'journey-artwork-slide'} key={step.number}>
            <JourneyArtwork index={index} instance="desktop" />
          </div>)}
        </div>
      </div>
      <div className="journey-timeline">
        <span className="journey-timeline-track" aria-hidden="true"><i className="journey-timeline-progress" style={{ transform: 'scaleY(0)' }}></i></span>
        {journeySteps.map((step, index) => <article className={index === 0 ? 'journey-step is-active' : 'journey-step'} aria-current={index === 0 ? 'step' : undefined} data-step-index={index} key={step.number}>
          <div className={index === 0 ? 'journey-mobile-artwork is-active' : 'journey-mobile-artwork'} aria-hidden="true">
            <JourneyArtwork index={index} instance="mobile" />
          </div>
          <span className="journey-step-number">{step.number}</span>
          <div className="journey-step-copy">
            <span className="journey-step-category">{step.category}</span>
            <h3>{step.title}</h3>
            <p>{step.copy}</p>
          </div>
        </article>)}
      </div>
    </div>
  );
}

export default function App() {
  const [view, setView] = useState<View>('home');
  const [openFaqs, setOpenFaqs] = useState<number[]>([]);
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const [workspaceTab, setWorkspaceTab] = useState<WorkspaceTab>('matches');
  const [workspaceFounderId, setWorkspaceFounderId] = useState<string | null>(null);
  const [profile, setProfile] = useState<CandidateProfile | null>(null);
  const [profileLoading, setProfileLoading] = useState(false);
  const [profileError, setProfileError] = useState('');
  const [profileLoadAttempt, setProfileLoadAttempt] = useState(0);
  const [currentUser, setCurrentUser] = useState<AuthUser | null>(null);
  const [authLoading, setAuthLoading] = useState(true);
  const [authBootstrapError, setAuthBootstrapError] = useState('');
  const [authMode, setAuthMode] = useState<AuthMode>(
    window.location.pathname === '/reset-password' ? 'reset' : 'login');
  const initialHashHandled = useRef(false);

  useEffect(() => {
    if (window.location.pathname === '/reset-password') {
      setAuthLoading(false);
      setView('auth');
      return;
    }
    fetch('/api/auth/me', { credentials: 'include' })
      .then((response) => response.status === 401 ? null : readJson<AuthUser>(response))
      .then((user) => {
        setCurrentUser(user);
        setView('home');
      })
      .catch((error: unknown) => {
        setCurrentUser(null);
        setAuthBootstrapError(userErrorMessage(error, 'Could not verify your session. Please try again.'));
        setView('auth');
      })
      .finally(() => setAuthLoading(false));
  }, []);

  async function logout() {
    try {
      await readJson<void>(await fetch('/api/auth/logout', { method: 'POST', credentials: 'include' }));
      setAuthBootstrapError('');
    } catch (logoutError) {
      setAuthBootstrapError(userErrorMessage(logoutError, 'Could not confirm logout with the server.'));
    }
    setCurrentUser(null);
    setAuthMode('login');
    setView('auth');
  }

  function openWorkspace(
    tab: WorkspaceTab = 'matches',
    founderId: string | null = null,
  ) {
    setWorkspaceTab(tab);
    setWorkspaceFounderId(founderId);
    setView('workspace');
  }

  useEffect(() => {
    if (view !== 'profile') return;
    let active = true;
    setProfileLoading(true);
    setProfileError('');
    fetch('/api/profile')
      .then((response) => response.status === 204 ? null : readJson<CandidateProfile>(response))
      .then((data) => { if (active) setProfile(data); })
      .catch((loadError: unknown) => {
        if (active) setProfileError(userErrorMessage(loadError, 'Could not load the saved profile.'));
      })
      .finally(() => { if (active) setProfileLoading(false); });
    return () => { active = false; };
  }, [profileLoadAttempt, view]);

  useEffect(() => {
    if (authLoading || view !== 'home') return;
    const navLinks = Array.from(document.querySelectorAll<HTMLAnchorElement>('.nav-links a[href^="#"]'));
    const navTargets = navLinks
      .map((link) => document.querySelector<HTMLElement>(link.getAttribute('href') ?? ''))
      .filter((target): target is HTMLElement => target !== null);
    if (!initialHashHandled.current) {
      initialHashHandled.current = true;
      navTargets.find((target) => `#${target.id}` === window.location.hash)
        ?.scrollIntoView({ block: 'start', behavior: 'smooth' });
    }
    const revealCards = document.querySelectorAll<HTMLElement>('.problem-section .contrast-grid article, .features-section .feature-grid article');
    revealCards.forEach((card) => card.classList.add('card-reveal-ready'));
    const revealObserver = new IntersectionObserver((entries) => {
      entries.forEach((entry) => {
        if (entry.isIntersecting && entry.target.classList.contains('card-reveal-ready')) {
          entry.target.classList.add('card-reveal-visible');
          revealObserver.unobserve(entry.target);
        }
      });
    }, { rootMargin: '0px 0px -8% 0px', threshold: 0.12 });
    revealCards.forEach((card) => revealObserver.observe(card));

    const navObserver = new IntersectionObserver(() => {
      const activationLine = window.innerHeight * 0.205;
      let activeNavTarget: HTMLElement | undefined;
      let latestTop = Number.NEGATIVE_INFINITY;
      navTargets.forEach((target) => {
        const top = target.getBoundingClientRect().top;
        if (top <= activationLine && top > latestTop) {
          activeNavTarget = target;
          latestTop = top;
        }
      });
      navLinks.forEach((link) => {
        const active = link.hash === (activeNavTarget ? `#${activeNavTarget.id}` : '');
        link.classList.toggle('is-active', active);
        if (active) link.setAttribute('aria-current', 'location');
        else link.removeAttribute('aria-current');
      });
      if (activeNavTarget && window.location.hash !== `#${activeNavTarget.id}`) {
        window.history.replaceState(window.history.state, '', `#${activeNavTarget.id}`);
      }
    }, { rootMargin: '-20% 0px -79% 0px', threshold: 0 });
    navTargets.forEach((target) => navObserver.observe(target));
    return () => {
      revealObserver.disconnect();
      navObserver.disconnect();
    };
  }, [authLoading, view]);

  useEffect(() => {
    if (authLoading || view !== 'home') return;
    const nav = document.querySelector('.landing-nav');
    const marker = document.querySelector('.nav-scroll-marker');
    const hero = document.querySelector('.hero-section');
    const ticker = document.querySelector('.capability-ticker');
    if (!nav || !marker || !hero || !ticker) return;
    const observer = new IntersectionObserver((entries) => {
      entries.forEach((entry) => {
        if (entry.target === marker) nav.classList.toggle('nav-scrolled', !entry.isIntersecting);
        if (entry.target === hero) hero.classList.toggle('motion-active', entry.isIntersecting);
        if (entry.target === ticker) ticker.classList.toggle('motion-active', entry.isIntersecting);
      });
    });
    observer.observe(marker);
    observer.observe(hero);
    observer.observe(ticker);
    return () => observer.disconnect();
  }, [authLoading, view]);

  function toggleFaq(index: number) {
    setOpenFaqs((open) => open.includes(index) ? open.filter((item) => item !== index) : [...open, index]);
  }

  if (authLoading) return (
    <main className="flex min-h-screen items-center justify-center bg-[#f4f5ef] text-sm text-[#647168]">
      Loading FounderReach…
    </main>
  );

  if (!currentUser && (view === 'profile' || view === 'discover' || view === 'workspace')) {
    return <AuthPage
      mode={authMode}
      onMode={(mode) => { setAuthBootstrapError(''); setAuthMode(mode); }}
      initialError={authBootstrapError}
      onAuthenticated={(user) => { setAuthBootstrapError(''); setCurrentUser(user); setView('home'); window.history.replaceState({}, '', '/'); }}
    />;
  }

  if (view === 'auth') return <AuthPage
    mode={authMode}
    onMode={(mode) => { setAuthBootstrapError(''); setAuthMode(mode); }}
    initialError={authBootstrapError}
    onAuthenticated={(user) => { setAuthBootstrapError(''); setCurrentUser(user); setView('home'); window.history.replaceState({}, '', '/'); }}
  />;

  if (view === 'profile') return <><aside className="app-sidebar" aria-label="Application navigation"><button className="brand-mark app-brand" type="button" onClick={() => setView('home')}><span className="brand-symbol">F</span><span>FounderReach</span></button><nav>{[['profile','Profile'],['discover','Ranked matches'],['database','My database'],['drafts','Email drafts'],['outreach','Outreach tracker']].map(([target,label]) => <button key={target} className={target === 'profile' ? 'app-nav-item active' : 'app-nav-item'} onClick={() => target === 'profile' ? setView('profile') : target === 'discover' ? setView('discover') : openWorkspace(target === 'database' ? 'database' : target === 'drafts' ? 'drafts' : 'outreach')}>{label}</button>)}</nav><button onClick={logout} className="app-user" title={currentUser?.fullName}><span>{currentUser ? currentUser.fullName.charAt(0).toUpperCase() : 'U'}</span><small>Log out</small></button></aside><ProfilePage
    initialProfile={profile}
    loading={profileLoading}
    loadError={profileError}
    onRetryLoad={() => setProfileLoadAttempt((attempt) => attempt + 1)}
    onBack={() => setView('home')}
    onDiscover={() => setView('discover')}
    onSaved={setProfile}
  /></>;

  if (view === 'discover') return <><aside className="app-sidebar" aria-label="Application navigation"><button className="brand-mark app-brand" type="button" onClick={() => setView('home')}><span className="brand-symbol">F</span><span>FounderReach</span></button><nav>{[['profile','Profile'],['discover','Ranked matches'],['database','My database'],['drafts','Email drafts'],['outreach','Outreach tracker']].map(([target,label]) => <button key={target} className={target === 'discover' ? 'app-nav-item active' : 'app-nav-item'} onClick={() => target === 'profile' ? setView('profile') : target === 'discover' ? setView('discover') : openWorkspace(target === 'database' ? 'database' : target === 'drafts' ? 'drafts' : 'outreach')}>{label}</button>)}</nav><button onClick={logout} className="app-user" title={currentUser?.fullName}><span>{currentUser ? currentUser.fullName.charAt(0).toUpperCase() : 'U'}</span><small>Log out</small></button></aside><DiscoverPage onBack={() => setView('home')} onProfile={() => setView('profile')} onWorkspace={openWorkspace} /></>;
  if (view === 'workspace') return <><aside className="app-sidebar" aria-label="Application navigation"><button className="brand-mark app-brand" type="button" onClick={() => setView('home')}><span className="brand-symbol">F</span><span>FounderReach</span></button><nav>{[['profile','Profile'],['discover','Ranked matches'],['database','My database'],['drafts','Email drafts'],['outreach','Outreach tracker']].map(([target,label]) => <button key={target} className={workspaceTab === (target === 'database' ? 'database' : target === 'drafts' ? 'drafts' : target === 'outreach' ? 'outreach' : 'matches') && target !== 'profile' ? 'app-nav-item active' : target === 'discover' && workspaceTab === 'matches' ? 'app-nav-item active' : 'app-nav-item'} onClick={() => target === 'profile' ? setView('profile') : target === 'discover' ? setView('discover') : openWorkspace(target === 'database' ? 'database' : target === 'drafts' ? 'drafts' : 'outreach')}>{label}</button>)}</nav><button onClick={logout} className="app-user" title={currentUser?.fullName}><span>{currentUser ? currentUser.fullName.charAt(0).toUpperCase() : 'U'}</span><small>Log out</small></button></aside><WorkspacePage activeTab={workspaceTab} onTabChange={setWorkspaceTab} initialFounderId={workspaceFounderId ?? undefined} onBack={() => setView('home')} onProfile={() => setView('profile')} onDiscover={() => setView('discover')} /></>;

  return (
    <main className="landing-page min-h-screen text-[#17231e]">
      <header className="landing-nav">
        <div className="landing-container nav-inner">
          <button className="brand-mark" type="button" onClick={() => setView('home')}>
            <span className="brand-symbol">F</span><span>FounderReach</span>
          </button>
          <nav className="nav-links" aria-label="Primary navigation">
            <a href="#how-it-works">How it works</a>
            <a href="#features">Features</a>
            <a href="#about">About</a>
          </nav>
          <div className="nav-actions">
            {currentUser
              ? <button className="button button-ghost" onClick={logout}>Log out</button>
              : <button className="button button-ghost" onClick={() => { setAuthMode('login'); setView('auth'); }}>Login</button>}
            <button className="button button-primary" onClick={() => currentUser ? setView('profile') : (setAuthMode('signup'), setView('auth'))}>Explore founders</button>
            <button
              className="mobile-menu-toggle"
              type="button"
              aria-label={mobileNavOpen ? 'Close navigation menu' : 'Open navigation menu'}
              aria-expanded={mobileNavOpen}
              aria-controls="mobile-navigation-menu"
              onClick={() => setMobileNavOpen((open) => !open)}
            >
              <span /><span /><span />
            </button>
          </div>
        </div>
        {mobileNavOpen && (
          <div className="mobile-primary-navigation" id="mobile-navigation-menu">
            <nav aria-label="Mobile primary navigation">
              <a href="#how-it-works" onClick={() => setMobileNavOpen(false)}>How it works</a>
              <a href="#features" onClick={() => setMobileNavOpen(false)}>Features</a>
              <a href="#about" onClick={() => setMobileNavOpen(false)}>About</a>
            </nav>
            <div className="mobile-menu-actions">
              {currentUser
                ? <button className="button button-ghost" onClick={() => { setMobileNavOpen(false); void logout(); }}>Log out</button>
                : <button className="button button-ghost" onClick={() => { setMobileNavOpen(false); setAuthMode('login'); setView('auth'); }}>Login</button>}
              <button className="button button-primary" onClick={() => { setMobileNavOpen(false); currentUser ? setView('profile') : (setAuthMode('signup'), setView('auth')); }}>Explore founders</button>
            </div>
          </div>
        )}
      </header>
      <span className="nav-scroll-marker" aria-hidden="true"></span>

      <section className="hero-section"><div className="landing-container hero-grid">
        <div className="hero-copy"><p className="eyebrow">Founder discovery, thoughtfully built</p><h1>Find the founders <em>worth talking to.</em></h1><p className="hero-lede">Discover India's startup founders, understand their journey, and build thoughtful conversations backed by real evidence.</p><div className="hero-actions"><button className="button button-primary button-large" onClick={() => currentUser ? setView('discover') : (setAuthMode('signup'), setView('auth'))}>Explore founders</button><a className="button button-secondary button-large" href="#how-it-works">How it works</a></div></div>
        <div className="hero-preview-stage">
          <div className="float-chip float-chip-score"><span>Evidence fit</span><strong>Preview</strong></div>
          <div className="float-chip float-chip-source"><span className="source-pulse"></span><div><strong>Source reviewed</strong><small>Context indicator</small></div></div>
          <div className="hero-preview-float">
            <div className="product-preview" aria-label="FounderReach dashboard preview"><div className="preview-topbar"><span className="preview-dot"></span><span className="preview-dot"></span><span className="preview-dot"></span><span className="preview-title">Founder discovery</span></div><div className="preview-body"><aside className="preview-sidebar"><span className="preview-logo">FR</span>{['Profile', 'Ranked matches', 'My database', 'Email drafts', 'Outreach'].map((item, index) => <span key={item} className={index === 1 ? 'preview-nav active' : 'preview-nav'}>{item}</span>)}</aside><div className="preview-content"><div className="preview-heading"><div><span className="preview-kicker">Curated matches</span><strong>Founders aligned with you</strong></div><span className="preview-avatar">A</span></div><div className="preview-search">Search founder or company</div><div className="preview-card"><div className="preview-company">A</div><div className="preview-card-copy"><strong>Founder profile</strong><span>Founder · Startup · India</span><div className="preview-tags"><span>Relevant experience</span><span>Source-backed</span></div></div><div className="preview-score">82<span>match</span></div></div><div className="preview-card"><div className="preview-company sage">B</div><div className="preview-card-copy"><strong>Founder profile</strong><span>Co-founder · Technology · India</span><div className="preview-tags"><span>Sector alignment</span><span>Evidence review</span></div></div><div className="preview-score">76<span>match</span></div></div></div></div></div>
          </div>
        </div>
        <a className="scroll-cue" href="#capabilities" aria-label="Scroll to FounderReach capabilities"><span></span>Scroll</a>
      </div></section>

      <section className="capability-ticker" id="capabilities" aria-label="FounderReach capabilities">
        <div className="ticker-track">
          {[0, 1].map((copy) => <div className="ticker-group" key={copy} aria-hidden={copy === 1}>
            {['Founder discovery', 'Resume-based matching', 'Evidence-backed profiles', 'Personalised outreach', 'Follow-up tracking'].map((item) => <span key={`${copy}-${item}`}><i>+</i>{item}</span>)}
          </div>)}
        </div>
      </section>

      <section className="problem-section" id="about"><div className="landing-container problem-grid"><div><p className="eyebrow">A better first conversation</p><h2>Good opportunities rarely start with a generic message.</h2></div><div className="contrast-grid"><article><span className="contrast-label muted">Generic approach</span><h3>Apply everywhere. Message anyone.</h3><p>Volume makes outreach feel transactional, and weak context makes it difficult for a founder to understand why you reached out.</p></article><article className="contrast-featured"><span className="contrast-label">Research-led approach</span><h3>Understand the person and the company.</h3><p>Build from your own experience, review relevant founder evidence, and prepare an introduction with a clear reason for connecting.</p></article></div></div></section>

      <section className="journey-section" id="how-it-works"><div className="landing-container"><div className="section-heading"><p className="eyebrow">How it works</p><h2>A clear path from profile to conversation.</h2></div><JourneyStory /></div></section>

      <section className="features-section" id="features"><div className="landing-container"><div className="section-heading"><p className="eyebrow">Built for considered outreach</p><h2>Everything you need to move from interest to action.</h2></div><div className="feature-grid">{[['01','Resume-based profile','Review and correct the fields used to understand your background.'],['02','Curated founder database','Discover Indian startup founders through a purpose-built, evidence-aware cohort.'],['03','Match explanations','See the profile dimensions that support or limit each recommendation.'],['04','Evidence-backed profiles','Inspect saved founder facts and source references before taking action.'],['05','Editable email drafts','Create introductions grounded in the founder and company evidence available to you.'],['06','Outreach tracking','Keep statuses, activity, notes, and follow-up dates organised.']].map(([number,title,copy]) => <article key={number}><span className="feature-number">{number}</span><h3>{title}</h3><p>{copy}</p></article>)}</div></div></section>

      <section className="trust-section"><div className="landing-container trust-grid"><div><p className="eyebrow">Source-aware by design</p><h2>Better context, with clear data boundaries.</h2></div><div className="trust-copy"><p>Founder details and available contact information should be reviewed alongside their supporting sources. A publicly published email is not the same as a deliverability-verified address.</p><p>FounderReach keeps this distinction visible throughout discovery, profile review, and email preparation.</p></div></div></section>

      <section className="faq-section"><div className="landing-container faq-grid"><div className="section-heading"><p className="eyebrow">Questions</p><h2>Frequently asked.</h2></div><div className="faq-list">{[['What does the match score mean?','It explains supported alignment across profile evidence dimensions. It is a relevance signal, not a probability of hiring or success.'],['Does a founder need to have an email?','No. Founders can appear in discovery even when no usable email is available.'],['Are test emails sent to founders?','No. Test-send routing is designed to deliver to the configured test inbox while displaying the founder as the intended recipient.'],['Can I edit an email before sending?','Yes. Draft subject and body fields remain editable and drafts can be saved or regenerated.']].map(([question,answer], index) => <div className={openFaqs.includes(index) ? 'faq-item is-open' : 'faq-item'} key={question}>
        <button className="faq-question" id={`faq-question-${index}`} type="button" aria-expanded={openFaqs.includes(index)} aria-controls={`faq-answer-${index}`} onClick={() => toggleFaq(index)}>{question}<span aria-hidden="true">+</span></button>
        <div className="faq-answer" id={`faq-answer-${index}`} role="region" aria-labelledby={`faq-question-${index}`} aria-hidden={!openFaqs.includes(index)}><div><p>{answer}</p></div></div>
      </div>)}</div></div></section>

      <section className="final-cta"><div className="landing-container final-cta-inner"><p className="eyebrow">Start with context</p><h2>Make the next conversation <em>worth having.</em></h2><button className="button button-primary button-large" onClick={() => currentUser ? setView('profile') : (setAuthMode('signup'), setView('auth'))}>Explore founders</button></div></section>

      <footer className="landing-footer"><div className="landing-container footer-inner"><div><div className="brand-mark footer-brand"><span className="brand-symbol">F</span><span>FounderReach</span></div><p>Thoughtful founder discovery for India.</p></div><nav aria-label="Footer navigation"><a href="#how-it-works">How it works</a><a href="#features">Features</a><a href="#about">About</a></nav></div></footer>
    </main>
  );
}
