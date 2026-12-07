import { useEffect, useRef, useState } from 'react';
import type { FormEvent, KeyboardEvent } from 'react';
import type { CandidateEducation, CandidateProfile, CandidateProject, WorkExperience } from './types';
import { apiFetch as fetch, ApiError, readJson, userErrorMessage } from './api';

type Props = {
  initialProfile: CandidateProfile | null;
  loading: boolean;
  loadError: string;
  onRetryLoad: () => void;
  onBack: () => void;
  onDiscover: () => void;
  onSaved: (profile: CandidateProfile) => void;
};

type ResumeReviewField = {
  path: string; value: string; evidence: string; section: string;
  confidence: string; extractionStatus: string; requiresReview: boolean;
};

type ResumeData = {
  id: string; originalFilename: string; parseStatus: string;
  parseMessage: string | null; reviewStatus: string;
  extraction?: {
    fullName?: string | null; institutionName?: string | null; degree?: string | null;
    fieldOfStudy?: string | null; graduationYear?: number | null; skills?: string[];
    reviewFields?: ResumeReviewField[];
  } | null;
};

const blankExperience: WorkExperience = {
  companyName: '', roleTitle: '', description: '', technologies: '', startDate: '', endDate: '', currentRole: false,
};

const blankProject: CandidateProject = {
  title: '', description: '', technologies: '',
};

const blankEducation: CandidateEducation = {
  institutionName: '', degree: '', fieldOfStudy: '', startYear: '', graduationYear: '', grade: '', location: '',
};

const emptyProfile: CandidateProfile = {
  displayName: '', institutionName: '', degree: '', fieldOfStudy: '', graduationYear: '',
  educationGrade: '', educationLocation: '',
  skills: [], interests: [], preferredRoles: [], preferredLocations: [], experiences: [],
  educations: [{ ...blankEducation }], projects: [],
};

type ResumePopulation = {
  profile: CandidateProfile;
  populatedFields: string[];
};

function isConfident(field: ResumeReviewField | undefined): field is ResumeReviewField {
  return field !== undefined
    && Boolean(field.value.trim())
    && (field.confidence === 'HIGH' || field.confidence === 'MEDIUM')
    && field.extractionStatus !== 'NOT_FOUND';
}

function resumeValues(fields: ResumeReviewField[], pattern: RegExp): string[] {
  return fields
    .filter((field) => pattern.test(field.path) && isConfident(field))
    .sort((left, right) => left.path.localeCompare(right.path, undefined, { numeric: true }))
    .map((field) => field.value.trim());
}

function uniqueTrimmed(values: string[], limit = Number.POSITIVE_INFINITY): string[] {
  const seen = new Set<string>();
  const result: string[] = [];
  for (const rawValue of values) {
    const value = rawValue.trim();
    const normalized = value.toLocaleLowerCase();
    if (!value || seen.has(normalized)) continue;
    seen.add(normalized);
    result.push(value);
    if (result.length >= limit) break;
  }
  return result;
}

function normalizedProjectText(value: string): string {
  return value.toLocaleLowerCase().replace(/[^a-z0-9]+/g, ' ').trim().replace(/\s+/g, ' ');
}

function projectIsFragment(value: string): boolean {
  return value.length < 2 || /^(projects?|personal projects?|academic projects?|project (name|description)|n\/?a|none|not specified)$/i.test(value);
}

function projectTokenSimilarity(left: string, right: string): number {
  const leftTokens = new Set(normalizedProjectText(left).split(' ').filter(Boolean));
  const rightTokens = new Set(normalizedProjectText(right).split(' ').filter(Boolean));
  if (!leftTokens.size || !rightTokens.size) return 0;
  const intersection = [...leftTokens].filter((token) => rightTokens.has(token)).length;
  return intersection / new Set([...leftTokens, ...rightTokens]).size;
}

function projectIsDuplicate(candidate: CandidateProject, existing: CandidateProject): boolean {
  const candidateTitle = normalizedProjectText(candidate.title);
  const existingTitle = normalizedProjectText(existing.title);
  if (candidateTitle && candidateTitle === existingTitle) return true;
  const candidateText = [candidate.title, candidate.description, candidate.technologies].join(' ');
  const existingText = [existing.title, existing.description, existing.technologies].join(' ');
  const normalizedCandidate = normalizedProjectText(candidateText);
  const normalizedExisting = normalizedProjectText(existingText);
  if (normalizedCandidate === normalizedExisting) return true;
  const titleSimilarity = projectTokenSimilarity(candidate.title, existing.title);
  const allTextSimilarity = projectTokenSimilarity(candidateText, existingText);
  return titleSimilarity >= 0.85 || allTextSimilarity >= 0.92;
}

function fieldErrorFor(errors: Record<string, string>, ...paths: string[]): string | undefined {
  for (const path of paths) {
    if (errors[path]) return errors[path];
    if (errors[`profile.${path}`]) return errors[`profile.${path}`];
  }
  return undefined;
}

function populateFromResume(fields: ResumeReviewField[]): ResumePopulation {
  const next = { ...emptyProfile };
  const populatedFields: string[] = [];
  const valueFor = (path: string) => {
    const field = fields.find((candidate) => candidate.path === path);
    return isConfident(field) ? field.value.trim() : undefined;
  };
  const setText = (label: string, extracted: string | undefined, set: (value: string) => void) => {
    if (!extracted) return;
    set(extracted);
    populatedFields.push(label);
  };

  setText('Full name', valueFor('personal.fullName'), (value) => { next.displayName = value; });

  const educationGroups = new Map<number, Record<string, string>>();
  for (const field of fields) {
    const match = /^education\[(\d+)\]\.(institutionName|degree|fieldOfStudy|startYear|graduationYear|grade|location)$/.exec(field.path);
    if (!match || !isConfident(field)) continue;
    const index = Number(match[1]);
    const record = educationGroups.get(index) ?? {};
    record[match[2]] = field.value.trim();
    educationGroups.set(index, record);
  }
  const extractedEducations: CandidateEducation[] = [...educationGroups.entries()]
    .sort(([left], [right]) => left - right)
    .map(([, record]) => ({
      ...blankEducation,
      institutionName: record.institutionName ?? '',
      degree: record.degree ?? '',
      fieldOfStudy: record.fieldOfStudy ?? '',
      startYear: record.startYear ?? '',
      graduationYear: record.graduationYear ?? '',
      grade: record.grade ?? '',
      location: record.location ?? '',
    }));
  if (extractedEducations.length) {
    next.educations = extractedEducations;
    const primary = extractedEducations[0];
    setText('Institution', primary.institutionName, (value) => { next.institutionName = value; });
    setText('Degree', primary.degree, (value) => { next.degree = value; });
    setText('Field of study', primary.fieldOfStudy, (value) => { next.fieldOfStudy = value; });
    setText('Education grade', primary.grade, (value) => { next.educationGrade = value; });
    setText('Education location', primary.location, (value) => { next.educationLocation = value; });
    const year = /^\d{4}$/.test(primary.graduationYear) ? Number(primary.graduationYear) : undefined;
    if (year !== undefined && year >= 1950 && year <= 2100) {
      next.graduationYear = year;
      populatedFields.push('Graduation year');
    }
  }

  const extractedSkills = resumeValues(fields, /^skills\[\d+\]$/);
  const suggestedSkills = fields
    .filter((field) => /^skills\[\d+\]\.suggestion$/.test(field.path) && field.value.trim())
    .sort((left, right) => left.path.localeCompare(right.path, undefined, { numeric: true }))
    .map((field) => field.value.trim());
  const allExtractedSkills = uniqueTrimmed([...extractedSkills, ...suggestedSkills], 30);
  if (allExtractedSkills.length) {
    next.skills = allExtractedSkills;
    populatedFields.push('Skills');
  }

  const extractedInterests = resumeValues(fields, /^interests\[\d+\]$/);
  if (extractedInterests.length) {
    next.interests = extractedInterests;
    populatedFields.push('Interests');
  }

  const experienceGroups = new Map<number, Record<string, string>>();
  for (const field of fields) {
    const match = /^experience\[(\d+)\]\.(companyName|roleTitle|responsibilities|achievements|technologies|startDate|endDate)$/.exec(field.path);
    if (!match || !isConfident(field)) continue;
    const index = Number(match[1]);
    const record = experienceGroups.get(index) ?? {};
    record[match[2]] = field.value.trim();
    experienceGroups.set(index, record);
  }
  const extractedExperiences: WorkExperience[] = [...experienceGroups.entries()]
    .sort(([left], [right]) => left - right)
    .flatMap(([, record]) => {
      const rawStartDate = record.startDate ?? '';
      const endDateText = record.endDate ?? '';
      const currentRole = /^(present|current|now)$/i.test(endDateText);
      const rawEndDate = currentRole ? '' : endDateText;
      const startDate = /^\d{4}-(0[1-9]|1[0-2])$/.test(rawStartDate) ? rawStartDate : '';
      const endDate = /^\d{4}-(0[1-9]|1[0-2])$/.test(rawEndDate) ? rawEndDate : '';
      const description = [record.responsibilities, record.achievements]
        .filter(Boolean).join('\n');
      const hasWorkIdentity = Boolean(record.companyName || record.roleTitle);
      const hasDateEvidence = Boolean(startDate || endDate || currentRole);
      if (!hasWorkIdentity || (!hasDateEvidence && !(record.companyName && record.roleTitle))) return [];
      return [{
        companyName: record.companyName ?? '', roleTitle: record.roleTitle ?? '', description,
        technologies: record.technologies ?? '', startDate, endDate, currentRole,
      }];
    });
  if (extractedExperiences.length) {
    next.experiences = extractedExperiences;
    populatedFields.push('Work experience');
  }

  const projectGroups = new Map<number, { fields: Record<string, string>; hasSupportedField: boolean }>();
  for (const field of fields) {
    const match = /^projects\[(\d+)\]\.(title|description|technologies|contributions|achievements)$/.exec(field.path);
    if (!match || !field.value.trim() || field.extractionStatus === 'NOT_FOUND') continue;
    const index = Number(match[1]);
    const group = projectGroups.get(index) ?? { fields: {}, hasSupportedField: false };
    group.fields[match[2]] = field.value.trim();
    group.hasSupportedField ||= field.confidence === 'HIGH' || field.confidence === 'MEDIUM';
    projectGroups.set(index, group);
  }
  const projectCandidates: CandidateProject[] = [...projectGroups.entries()]
    .sort(([left], [right]) => left - right)
    .filter(([, group]) => group.hasSupportedField)
    .map(([, group]) => ({
      title: projectIsFragment(group.fields.title ?? '') ? '' : (group.fields.title ?? ''),
      description: [group.fields.description, group.fields.contributions, group.fields.achievements]
        .map((value) => value?.trim() ?? '')
        .filter((value) => value && !projectIsFragment(value))
        .join('\n'),
      technologies: projectIsFragment(group.fields.technologies ?? '') ? '' : (group.fields.technologies ?? ''),
    }))
    .filter((project) => [project.title, project.description, project.technologies]
      .filter((value) => value.trim()).length >= 2);
  const extractedProjects = projectCandidates.filter((project, index) =>
    !projectCandidates.slice(0, index).some((earlier) => projectIsDuplicate(project, earlier)))
    .slice(0, 3);
  if (extractedProjects.length) {
    next.projects = extractedProjects;
    populatedFields.push('Projects');
  }

  return { profile: next, populatedFields };
}

function needsManualCompletion(profile: CandidateProfile): boolean {
  return !profile.displayName.trim()
    || !profile.institutionName.trim()
    || !profile.degree.trim()
    || !profile.fieldOfStudy.trim()
    || profile.graduationYear === ''
    || !profile.skills.length
    || !profile.interests.length
    || !profile.preferredRoles.length
    || !profile.preferredLocations.length
    || profile.experiences.some((experience) => !experience.companyName.trim()
      || !experience.roleTitle.trim()
      || !experience.description.trim()
      || !experience.startDate
      || (!experience.currentRole && !experience.endDate));
}

const collegeSuggestions = [
  'Indian Institute of Science, Bengaluru', 'IIT Bombay', 'IIT Delhi', 'IIT Madras', 'IIT Kanpur',
  'IIT Kharagpur', 'IIT Hyderabad', 'IIT Roorkee', 'IIT Guwahati', 'BITS Pilani',
  'Delhi University', 'Jawaharlal Nehru University', 'Anna University', 'VIT Vellore',
  'Manipal Institute of Technology', 'NIT Tiruchirappalli', 'NIT Surathkal', 'NIT Warangal',
  'IIM Ahmedabad', 'IIM Bangalore', 'Christ University', 'SRM Institute of Science and Technology',
];

const skillSuggestions = [
  'Java', 'Python', 'JavaScript', 'TypeScript', 'C++', 'C#', 'Kotlin', 'Go', 'Ruby', 'PHP', 'Swift', 'Rust',
  'Spring', 'Spring Boot', 'Hibernate', 'Maven', 'Gradle', 'JUnit', 'React', 'Angular', 'Vue.js', 'Node.js',
  'Express.js', 'Django', 'Flask', 'FastAPI', '.NET', 'HTML/CSS', 'Tailwind CSS', 'REST APIs', 'GraphQL',
  'SQL', 'PostgreSQL', 'MySQL', 'MongoDB', 'Redis', 'Apache Kafka', 'AWS', 'Azure', 'Google Cloud',
  'Docker', 'Kubernetes', 'Git', 'GitHub', 'CI/CD', 'Linux', 'Bash', 'Data analysis', 'Data visualization',
  'Machine learning', 'Deep learning', 'Natural language processing', 'Statistics', 'Excel', 'Power BI', 'Tableau',
  'Figma', 'UI/UX design', 'User research', 'Wireframing', 'Product management', 'Product strategy',
  'Project management', 'Agile/Scrum', 'Market research', 'Financial analysis', 'Sales', 'Business development',
  'Digital marketing', 'SEO', 'Content writing', 'Social media marketing', 'Operations', 'Communication',
  'Presentation skills', 'Leadership', 'Problem solving',
];

const interestSuggestions = [
  'Fintech', 'Healthtech', 'Edtech', 'E-commerce', 'Artificial intelligence', 'SaaS',
  'Developer tools', 'Climate tech', 'Consumer internet', 'Enterprise software', 'Social impact',
  'Cybersecurity', 'Agritech', 'Logistics', 'Mobility', 'Gaming', 'Robotics', 'Travel', 'Creator economy',
];

const roleSuggestions = [
  'Software engineer', 'Backend engineer', 'Frontend engineer', 'Full-stack engineer',
  'Data analyst', 'Product manager', 'Product designer', 'Business development',
  'Growth marketing', 'Data scientist', 'Machine learning engineer', 'DevOps engineer', 'QA engineer',
  'Security engineer', 'Operations', 'Founder’s office',
];

const locationSuggestions = [
  'Bengaluru', 'Mumbai', 'Delhi NCR', 'Hyderabad', 'Pune', 'Chennai', 'Gurugram',
  'Ahmedabad', 'Kolkata', 'Jaipur', 'Indore', 'Remote', 'Anywhere in India',
];

function normalize(profile: CandidateProfile | null): CandidateProfile {
  if (!profile) return emptyProfile;
  const educationRecords = profile.educations?.length ? profile.educations : [{
    ...blankEducation,
    institutionName: profile.institutionName ?? '',
    degree: profile.degree ?? '',
    fieldOfStudy: profile.fieldOfStudy ?? '',
    graduationYear: profile.graduationYear === '' ? '' : String(profile.graduationYear),
    grade: profile.educationGrade ?? '',
    location: profile.educationLocation ?? '',
  }];
  return {
    ...emptyProfile,
    ...profile,
    educationGrade: profile.educationGrade ?? '',
    educationLocation: profile.educationLocation ?? '',
    skills: uniqueTrimmed(profile.skills ?? [], 30),
    interests: profile.interests ?? [],
    preferredRoles: profile.preferredRoles ?? [],
    preferredLocations: profile.preferredLocations ?? [],
    educations: educationRecords.map((education) => ({
      ...blankEducation,
      ...education,
      institutionName: education.institutionName ?? '',
      degree: education.degree ?? '',
      fieldOfStudy: education.fieldOfStudy ?? '',
      startYear: education.startYear ?? '',
      graduationYear: education.graduationYear ?? '',
      grade: education.grade ?? '',
      location: education.location ?? '',
    })),
    experiences: (profile.experiences ?? []).map((experience) => ({
      ...blankExperience,
      ...experience,
      technologies: experience.technologies ?? '',
    })),
    projects: (profile.projects ?? []).map((project) => ({
      ...blankProject,
      ...project,
      title: project.title ?? '',
      description: project.description ?? '',
      technologies: project.technologies ?? '',
    })),
  };
}

function TagPicker({
  label, description, options, values, onChange, maxItems,
}: {
  label: string;
  description: string;
  options: string[];
  values: string[];
  onChange: (next: string[]) => void;
  maxItems?: number;
}) {
  const [customValue, setCustomValue] = useState('');
  const [showAll, setShowAll] = useState(false);
  const [limitReached, setLimitReached] = useState(false);
  const baseVisibleOptions = showAll ? options : options.slice(0, 12);
  const visibleOptions = [
    ...baseVisibleOptions,
    ...values.filter((value) => !baseVisibleOptions.includes(value)),
  ];

  function toggle(value: string) {
    const existing = values.find((item) => item.toLocaleLowerCase() === value.toLocaleLowerCase());
    if (existing) {
      onChange(values.filter((item) => item.toLocaleLowerCase() !== value.toLocaleLowerCase()));
      setLimitReached(false);
      return;
    }
    if (maxItems !== undefined && values.length >= maxItems) {
      setLimitReached(true);
      return;
    }
    onChange(uniqueTrimmed([...values, value], maxItems));
    setLimitReached(false);
  }

  function addCustom() {
    const value = customValue.trim();
    if (!value) return;
    if (values.some((item) => item.toLocaleLowerCase() === value.toLocaleLowerCase())) {
      setCustomValue('');
      return;
    }
    if (maxItems !== undefined && values.length >= maxItems) {
      setLimitReached(true);
      return;
    }
    onChange(uniqueTrimmed([...values, value], maxItems));
    setLimitReached(false);
    setCustomValue('');
  }

  function handleKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'Enter') {
      event.preventDefault();
      addCustom();
    }
  }

  return (
    <fieldset className="space-y-3">
      <legend className="text-sm font-semibold">{label} <span className="text-[#b24b38]">Required</span></legend>
      <p className="text-sm text-[#718077]">{description}</p>
      <div className="flex flex-wrap gap-2">
        {visibleOptions.map((option) => {
          const selected = values.some((value) => value.toLocaleLowerCase() === option.toLocaleLowerCase());
          return <button key={option} type="button" aria-pressed={selected} onClick={() => toggle(option)} className={`rounded-full border px-3 py-2 text-sm transition ${selected ? 'border-[#245d42] bg-[#e8f2e9] font-semibold text-[#245d42]' : 'border-[#d4ded5] bg-white text-[#526158] hover:border-[#86a58e]'}`}>{selected ? '✓ ' : '+ '}{option}</button>;
        })}
        {!showAll && options.length > 12 && <button type="button" onClick={() => setShowAll(true)} className="rounded-full px-3 py-2 text-sm font-medium text-[#276444]">More options</button>}
      </div>
      {maxItems !== undefined && <p className="text-xs text-[#718077]">{values.length} of {maxItems} selected.</p>}
      <div className="flex flex-col gap-2 sm:flex-row">
        <input className="form-input sm:max-w-sm" value={customValue} onChange={(event) => setCustomValue(event.target.value)} onKeyDown={handleKeyDown} placeholder={`Add another ${label.toLowerCase().replace(/s$/, '')}`} aria-label={`Add custom ${label.toLowerCase()}`} />
        <button type="button" onClick={addCustom} className="rounded-xl border border-[#bdc9bf] px-4 py-2 text-sm font-semibold">Add custom</button>
      </div>
      {limitReached && <p role="alert" className="text-xs text-red-800">You can add up to {maxItems} {label.toLowerCase()}. Remove one before adding another.</p>}
      {values.length === 0 && <p className="text-xs text-[#9b4e3f]">Choose at least one option.</p>}
    </fieldset>
  );
}

export default function ProfilePage({ initialProfile, loading, loadError, onRetryLoad, onBack, onDiscover, onSaved }: Props) {
  const [profile, setProfile] = useState<CandidateProfile>(() => normalize(initialProfile));
  const profileRef = useRef(profile);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [saved, setSaved] = useState(false);
  const [resumeBusy, setResumeBusy] = useState(false);
  const [resume, setResume] = useState<ResumeData | null>(null);
  const [resumeError, setResumeError] = useState('');
  const [resumeMessage, setResumeMessage] = useState('');
  const [resumeMessageIsSuccess, setResumeMessageIsSuccess] = useState(false);

  useEffect(() => {
    const next = normalize(initialProfile);
    profileRef.current = next;
    setProfile(next);
  }, [initialProfile]);
  useEffect(() => {
    fetch('/api/resumes/current')
      .then((response) => response.status === 204 ? null : readJson<ResumeData>(response))
      .then((data: ResumeData | null) => {
        setResume(data);
      })
      .catch((resumeError) => {
        setResume(null);
        setResumeError(userErrorMessage(resumeError, 'The saved resume could not be loaded.'));
      });
  }, []);

  function update<K extends keyof CandidateProfile>(field: K, value: CandidateProfile[K]) {
    const next = { ...profileRef.current, [field]: value };
    profileRef.current = next;
    setProfile(next);
    setSaved(false);
    setError('');
    setFieldErrors({});
  }

  function updateExperience(index: number, field: keyof WorkExperience, value: string | boolean) {
    const experiences = [...profile.experiences];
    experiences[index] = { ...experiences[index], [field]: value };
    if (field === 'currentRole' && value === true) experiences[index].endDate = '';
    update('experiences', experiences);
  }

  function updateProject(index: number, field: keyof CandidateProject, value: string) {
    const projects = [...profile.projects];
    projects[index] = { ...projects[index], [field]: value };
    update('projects', projects);
  }

  function updateEducation(index: number, field: keyof CandidateEducation, value: string) {
    const educations = [...profileRef.current.educations];
    educations[index] = { ...educations[index], [field]: value };
    const primary = educations[0] ?? blankEducation;
    const graduationYear: number | '' = /^\d{4}$/.test(primary.graduationYear)
      ? Number(primary.graduationYear)
      : '';
    const next = {
      ...profileRef.current,
      educations,
      institutionName: primary.institutionName,
      degree: primary.degree,
      fieldOfStudy: primary.fieldOfStudy,
      graduationYear,
      educationGrade: primary.grade,
      educationLocation: primary.location,
    };
    profileRef.current = next;
    setProfile(next);
    setSaved(false);
    setError('');
    setFieldErrors({});
  }

  async function uploadResume(file: File) {
    setResumeBusy(true);
    setResumeError('');
    setResumeMessage('');
    try {
      const form = new FormData();
      form.append('file', file);
      const payload = await readJson<ResumeData>(await fetch('/api/resumes/upload', {
        method: 'POST',
        body: form,
      }));
      setResume(payload);
      setResumeError('');
    } catch (resumeError) {
      setResumeError(userErrorMessage(resumeError, 'Resume could not be uploaded.'));
    } finally {
      setResumeBusy(false);
    }
  }

  async function parseResume() {
    if (!resume) return;
    setResumeBusy(true);
    setResumeError('');
    setResumeMessage('');
    try {
      const payload = await readJson<ResumeData>(await fetch(`/api/resumes/${resume.id}/parse`, { method: 'POST' }));
      setResume(payload);
      const fields = payload.extraction?.reviewFields ?? [];
      if (payload.parseStatus !== 'EXTRACTED') {
        setResumeMessage(payload.parseMessage || 'Resume extraction did not complete. Check that the document is readable and try again.');
        setResumeMessageIsSuccess(false);
      } else {
        const population = populateFromResume(fields);
        profileRef.current = population.profile;
        setProfile(population.profile);
        setSaved(false);
        setError('');
        const completionMessage = needsManualCompletion(population.profile)
          ? ' Some required fields still need manual completion.'
          : '';
        if (population.populatedFields.length) {
          setResumeMessage(`Resume extracted successfully. Your profile has been populated with the available information.${completionMessage} Please review and save.`);
          setResumeMessageIsSuccess(true);
        } else {
          setResumeMessage('No supported profile fields were confidently extracted. The profile fields are blank; please complete them manually and save.');
          setResumeMessageIsSuccess(false);
        }
      }
      setResumeError('');
    } catch (resumeError) {
      setResumeError(userErrorMessage(resumeError, 'Resume could not be parsed.'));
    } finally {
      setResumeBusy(false);
    }
  }

  async function removeResume() {
    if (!resume) return;
    setResumeBusy(true);
    setResumeError('');
    try {
      await readJson<void>(await fetch(`/api/resumes/${resume.id}`, { method: 'DELETE' }));
      setResume(null);
      setResumeMessage('');
      setResumeMessageIsSuccess(false);
      setResumeError('');
    } catch (resumeError) {
      setResumeError(userErrorMessage(resumeError, 'Resume could not be removed.'));
    } finally {
      setResumeBusy(false);
    }
  }

  async function saveProfile(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!profile.skills.length || !profile.interests.length
      || !profile.preferredRoles.length || !profile.preferredLocations.length) {
      setError('Choose at least one skill, interest, role, and location to make your profile useful for matching.');
      return;
    }
    if (profile.skills.length > 30) {
      setError('A profile can include up to 30 skills. Remove skills from the Skills section before saving.');
      return;
    }
    setSaving(true);
    setError('');
    setFieldErrors({});
    setSaved(false);
    const profileToSave = {
      ...profile,
      educations: profile.educations.filter((education, index) => index === 0
        || Object.values(education).some((value) => value.trim())),
      projects: profile.projects.filter((project) =>
        Object.values(project).some((value) => value.trim())),
    };
    try {
      let savedProfile: CandidateProfile;
      if (resume?.parseStatus === 'EXTRACTED' && resume.reviewStatus === 'REVIEW_REQUIRED') {
        const approval = await readJson<ResumeData>(await fetch(`/api/resumes/${resume.id}/approve`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            profile: profileToSave,
            approvedFieldPaths: [],
          }),
        }));
        setResume(approval);
        const profilePayload = await readJson<CandidateProfile>(await fetch('/api/profile'));
        savedProfile = normalize(profilePayload);
      } else {
        const payload = await readJson<CandidateProfile>(await fetch('/api/profile', {
          method: 'PUT',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(profileToSave),
        }));
        savedProfile = normalize(payload);
      }
      profileRef.current = savedProfile;
      setProfile(savedProfile);
      onSaved(savedProfile);
      setSaved(true);
    } catch (saveError) {
      setError(userErrorMessage(saveError, 'Profile could not be saved. Please try again.'));
      setFieldErrors(saveError instanceof ApiError ? saveError.fieldErrors : {});
    } finally {
      setSaving(false);
    }
  }

  const parseWarning = resume && (resume.parseStatus === 'OCR_REQUIRED' || resume.parseStatus === 'FAILED')
    ? resume.parseMessage
    : null;
  const visibleResumeMessage = parseWarning || resumeMessage || resume?.parseMessage;

  return (
    <main className="min-h-screen bg-[#f4f5ef] px-5 py-8 text-[#17231e] md:px-8 md:py-10">
      <div className="mx-auto max-w-4xl">
        <button className="mb-6 text-sm font-semibold text-[#46705a]" type="button" onClick={onBack}>← Back to home</button>
        <section className="rounded-3xl border border-[#dce5dc] bg-white p-6 shadow-sm md:p-10">
          <p className="text-sm font-semibold uppercase tracking-[.16em] text-[#46705a]">Your profile · Used to find relevant founders</p>
          <h1 className="mt-3 text-3xl font-semibold tracking-tight">Tell us what you bring and what you want to do</h1>
          <p className="mt-3 max-w-3xl leading-7 text-[#647168]">Your skills help describe your background. Your interests and target roles help us look for startups in related industries. Work experience is optional.</p>

          {loadError && <div role="alert" className="mt-6 rounded-xl bg-red-50 p-4 text-sm text-red-800"><p>{loadError}</p><button type="button" onClick={onRetryLoad} className="mt-2 font-semibold underline">Retry loading profile</button></div>}
          {(profile.legacyEducation || profile.legacyExperience) && <aside className="mt-6 rounded-2xl border border-[#e7ddc6] bg-[#fcf8ed] p-4">
            <p className="text-sm font-semibold text-[#705a2f]">Details from your earlier profile are preserved</p>
            {profile.legacyEducation && <p className="mt-2 whitespace-pre-wrap text-sm leading-6 text-[#6c634f]"><span className="font-medium">Earlier education:</span> {profile.legacyEducation}</p>}
            {profile.legacyExperience && <p className="mt-2 whitespace-pre-wrap text-sm leading-6 text-[#6c634f]"><span className="font-medium">Earlier experience notes:</span> {profile.legacyExperience}</p>}
            <p className="mt-2 text-xs text-[#81775f]">Use the structured fields below to update these details.</p>
          </aside>}

          {loading ? <p className="mt-8 text-[#647168]">Loading your saved profile…</p> : (
            <form className="mt-8 space-y-9" onSubmit={saveProfile}>
              <section className="rounded-2xl border border-[#dce5dc] bg-[#fbfcfa] p-5">
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div><h2 className="text-lg font-semibold">Upload a resume <span className="text-sm font-normal text-[#718077]">Optional</span></h2><p className="mt-1 text-sm text-[#718077]">PDF or DOCX, up to 10 MB. Parsing replaces the profile form with supported extracted facts for your review, including up to 3 complete projects and 30 unique skills. You can still add up to 10 projects manually.</p></div>
                  {resume && <button type="button" disabled={resumeBusy} onClick={removeResume} className="text-sm font-semibold text-[#9b4e3f]">Remove resume</button>}
                </div>
                {resumeError && <p role="alert" className="mt-3 rounded-xl bg-red-50 p-3 text-sm text-red-800">{resumeError}</p>}
                {resume ? <div className="mt-4 rounded-xl bg-white p-4">
                  <p className="text-sm font-semibold">{resume.originalFilename}</p>
                  <p className="mt-1 text-xs text-[#718077]">Status: {resume.parseStatus.replaceAll('_', ' ').toLowerCase()}</p>
                  {resume.parseStatus !== 'OCR_REQUIRED' && (resume.parseStatus !== 'EXTRACTED' || !resumeMessage) && <button type="button" disabled={resumeBusy} onClick={parseResume} className="mt-3 rounded-lg bg-[#245d42] px-3 py-2 text-xs font-semibold text-white disabled:opacity-50">{resumeBusy ? 'Extracting…' : 'Extract Resume'}</button>}
                  {visibleResumeMessage && <p role={resumeMessageIsSuccess && !parseWarning ? 'status' : 'alert'} className={`mt-3 rounded-xl p-3 text-sm ${resumeMessageIsSuccess && !parseWarning ? 'bg-[#edf6ee] text-[#245d42]' : 'bg-[#fcf8ed] text-[#80612a]'}`}>{visibleResumeMessage}</p>}
                  {resume.parseStatus === 'EXTRACTED' && <p className="mt-2 text-xs text-[#78857b]">Multi-column PDFs can affect reading order; double-check the populated profile fields.</p>}
                  {resume.reviewStatus === 'APPROVED' && !resumeMessage && <p className="mt-3 text-xs text-[#52705b]">This resume extraction was included with a saved profile.</p>}
                </div> : <label className="mt-4 block text-sm font-semibold">Choose resume<input className="form-input mt-2" type="file" accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document" disabled={resumeBusy} onChange={(event) => { const file = event.target.files?.[0]; if (file) void uploadResume(file); }} /></label>}
              </section>
              <section className="space-y-5">
                <div><h2 className="text-lg font-semibold">A few essentials</h2><p className="mt-1 text-sm text-[#718077]">These fields are needed to personalize your matches.</p></div>
                <label className="block text-sm font-semibold">Full name <span className="text-[#b24b38]">Required</span>
                  <input className="form-input mt-2" autoComplete="name" maxLength={160} required value={profile.displayName} onChange={(event) => update('displayName', event.target.value)} placeholder="Your name" />
                  {fieldErrorFor(fieldErrors, 'displayName') && <span className="mt-1 block text-xs font-normal text-red-800">{fieldErrorFor(fieldErrors, 'displayName')}</span>}
                </label>
                <section className="border-t border-[#e7ece7] pt-5">
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div><h2 className="text-lg font-semibold">Education history</h2><p className="mt-1 text-sm text-[#718077]">Add each degree or program. The first entry is used as your primary education.</p></div>
                    <button type="button" disabled={profile.educations.length >= 10} onClick={() => update('educations', [...profile.educations, { ...blankEducation }])} className="rounded-xl border border-[#bdc9bf] px-4 py-2.5 text-sm font-semibold text-[#245d42] disabled:opacity-50">＋ Add education</button>
                  </div>
                  <datalist id="college-suggestions">{collegeSuggestions.map((college) => <option key={college} value={college} />)}</datalist>
                  <datalist id="degree-options"><option value="B.Tech" /><option value="B.E." /><option value="B.Sc." /><option value="BCA" /><option value="BBA" /><option value="M.Tech" /><option value="M.Sc." /><option value="MBA" /><option value="PhD" /><option value="Diploma" /></datalist>
                  <datalist id="study-options"><option value="Computer Science" /><option value="Information Technology" /><option value="Electronics" /><option value="Business Administration" /><option value="Economics" /><option value="Design" /><option value="Mechanical Engineering" /><option value="Electrical Engineering" /></datalist>
                  <div className="mt-5 space-y-4">
                    {profile.educations.map((education, index) => <fieldset key={index} className="rounded-2xl border border-[#dce5dc] p-4 md:p-5">
                      <div className="mb-4 flex items-center justify-between"><legend className="font-semibold">Education {index + 1}{index === 0 ? ' · Primary' : ''}</legend>{index > 0 && <button type="button" onClick={() => update('educations', profile.educations.filter((_, itemIndex) => itemIndex !== index))} className="text-sm font-medium text-[#9b4e3f]">Remove</button>}</div>
                      <label className="block text-sm font-semibold">College or university {index === 0 && <span className="text-[#b24b38]">Required</span>}
                        <input className="form-input mt-2" list="college-suggestions" maxLength={240} required={index === 0} value={education.institutionName} onChange={(event) => updateEducation(index, 'institutionName', event.target.value)} placeholder="Start typing, or enter any institution" />
                        {fieldErrorFor(fieldErrors, index === 0 ? 'institutionName' : `educations[${index}].institutionName`) && <span className="mt-1 block text-xs font-normal text-red-800">{fieldErrorFor(fieldErrors, index === 0 ? 'institutionName' : `educations[${index}].institutionName`)}</span>}
                      </label>
                      <div className="mt-4 grid gap-4 sm:grid-cols-2">
                        <label className="block text-sm font-semibold">Degree {index === 0 && <span className="text-[#b24b38]">Required</span>}
                          <input className="form-input mt-2" list="degree-options" maxLength={120} required={index === 0} value={education.degree} onChange={(event) => updateEducation(index, 'degree', event.target.value)} placeholder="e.g. B.Tech, BBA, M.Sc." />
                          {fieldErrorFor(fieldErrors, index === 0 ? 'degree' : `educations[${index}].degree`) && <span className="mt-1 block text-xs font-normal text-red-800">{fieldErrorFor(fieldErrors, index === 0 ? 'degree' : `educations[${index}].degree`)}</span>}
                        </label>
                        <label className="block text-sm font-semibold">Field of study {index === 0 && <span className="text-[#b24b38]">Required</span>}
                          <input className="form-input mt-2" list="study-options" maxLength={160} required={index === 0} value={education.fieldOfStudy} onChange={(event) => updateEducation(index, 'fieldOfStudy', event.target.value)} placeholder="e.g. Computer Science" />
                          {fieldErrorFor(fieldErrors, index === 0 ? 'fieldOfStudy' : `educations[${index}].fieldOfStudy`) && <span className="mt-1 block text-xs font-normal text-red-800">{fieldErrorFor(fieldErrors, index === 0 ? 'fieldOfStudy' : `educations[${index}].fieldOfStudy`)}</span>}
                        </label>
                      </div>
                      <div className="mt-4 grid gap-4 sm:grid-cols-2">
                        <label className="block text-sm font-semibold">Start year <span className="font-normal text-[#718077]">Optional</span>
                          <input className="form-input mt-2" type="number" min={1950} max={2100} value={education.startYear} onChange={(event) => updateEducation(index, 'startYear', event.target.value)} />
                        </label>
                        <label className="block text-sm font-semibold">Graduation year {index === 0 && <span className="text-[#b24b38]">Required</span>}
                          <input className="form-input mt-2" type="number" min={1950} max={2100} required={index === 0} value={education.graduationYear} onChange={(event) => updateEducation(index, 'graduationYear', event.target.value)} />
                          {fieldErrorFor(fieldErrors, index === 0 ? 'graduationYear' : `educations[${index}].graduationYear`) && <span className="mt-1 block text-xs font-normal text-red-800">{fieldErrorFor(fieldErrors, index === 0 ? 'graduationYear' : `educations[${index}].graduationYear`)}</span>}
                        </label>
                      </div>
                      <div className="mt-4 grid gap-4 sm:grid-cols-2">
                        <label className="block text-sm font-semibold">Education grade <span className="font-normal text-[#718077]">Optional</span>
                          <input className="form-input mt-2" maxLength={80} value={education.grade} onChange={(event) => updateEducation(index, 'grade', event.target.value)} placeholder="e.g. CGPA 8.68/10 or 92%" />
                        </label>
                        <label className="block text-sm font-semibold">Education location <span className="font-normal text-[#718077]">Optional</span>
                          <input className="form-input mt-2" maxLength={200} value={education.location} onChange={(event) => updateEducation(index, 'location', event.target.value)} placeholder="City, country" />
                        </label>
                      </div>
                    </fieldset>)}
                  </div>
                </section>
              </section>

              <section className="border-t border-[#e7ece7] pt-8">
                <TagPicker label="Skills" description="Choose up to 30 skills you can use today. The list is a starting point; add any skill that is missing." options={skillSuggestions} values={profile.skills} maxItems={30} onChange={(value) => update('skills', value)} />
                {fieldErrorFor(fieldErrors, 'skills') && <p className="mt-2 text-xs text-red-800">{fieldErrorFor(fieldErrors, 'skills')}</p>}
              </section>

              <section className="border-t border-[#e7ece7] pt-8">
                <TagPicker label="Interests and sectors" description="Choose up to 20 areas you want to work on. These guide startup discovery." options={interestSuggestions} values={profile.interests} maxItems={20} onChange={(value) => update('interests', value)} />
              </section>

              <section className="border-t border-[#e7ece7] pt-8">
                <TagPicker label="Roles you are looking for" description="Pick up to 20 roles. You can also add a title that is not listed." options={roleSuggestions} values={profile.preferredRoles} maxItems={20} onChange={(value) => update('preferredRoles', value)} />
              </section>

              <section className="border-t border-[#e7ece7] pt-8">
                <TagPicker label="Preferred locations" description="Select up to 20 cities, remote, or anywhere in India. Add another city if you need it." options={locationSuggestions} values={profile.preferredLocations} maxItems={20} onChange={(value) => update('preferredLocations', value)} />
              </section>

              <section className="border-t border-[#e7ece7] pt-8">
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div><h2 className="text-lg font-semibold">Work experience <span className="text-sm font-normal text-[#718077]">Optional</span></h2><p className="mt-1 text-sm text-[#718077]">Add internships, jobs, or other roles. You can add more than one.</p></div>
                  <button type="button" disabled={profile.experiences.length >= 10} onClick={() => update('experiences', [...profile.experiences, { ...blankExperience }])} className="rounded-xl border border-[#bdc9bf] px-4 py-2.5 text-sm font-semibold text-[#245d42] disabled:opacity-50">＋ Add experience</button>
                </div>
                {profile.experiences.length === 0 ? <p className="mt-4 rounded-2xl bg-[#f4f7f2] p-4 text-sm text-[#718077]">No experience added. You can leave this section empty.</p> : (
                  <div className="mt-5 space-y-4">
                    {profile.experiences.map((experience, index) => <fieldset key={index} className="rounded-2xl border border-[#dce5dc] p-4 md:p-5">
                      <div className="mb-4 flex items-center justify-between"><legend className="font-semibold">Experience {index + 1}</legend><button type="button" onClick={() => update('experiences', profile.experiences.filter((_, itemIndex) => itemIndex !== index))} className="text-sm font-medium text-[#9b4e3f]">Remove</button></div>
                      <div className="grid gap-4 sm:grid-cols-2">
                        <label className="block text-sm font-medium">Company <input className="form-input mt-2" required maxLength={200} value={experience.companyName} onChange={(event) => updateExperience(index, 'companyName', event.target.value)} placeholder="Company or organization" />{fieldErrorFor(fieldErrors, `experiences[${index}].companyName`) && <span className="mt-1 block text-xs font-normal text-red-800">{fieldErrorFor(fieldErrors, `experiences[${index}].companyName`)}</span>}</label>
                        <label className="block text-sm font-medium">Role <input className="form-input mt-2" required maxLength={160} value={experience.roleTitle} onChange={(event) => updateExperience(index, 'roleTitle', event.target.value)} placeholder="e.g. Software engineering intern" />{fieldErrorFor(fieldErrors, `experiences[${index}].roleTitle`) && <span className="mt-1 block text-xs font-normal text-red-800">{fieldErrorFor(fieldErrors, `experiences[${index}].roleTitle`)}</span>}</label>
                      </div>
                      <label className="mt-4 block text-sm font-medium">What did you work on? <textarea className="form-input mt-2" rows={3} required maxLength={2000} value={experience.description} onChange={(event) => updateExperience(index, 'description', event.target.value)} placeholder="Describe your responsibilities or impact" />{fieldErrorFor(fieldErrors, `experiences[${index}].description`) && <span className="mt-1 block text-xs font-normal text-red-800">{fieldErrorFor(fieldErrors, `experiences[${index}].description`)}</span>}</label>
                      <label className="mt-4 block text-sm font-medium">Technologies <span className="font-normal text-[#718077]">Optional</span> <input className="form-input mt-2" maxLength={1000} value={experience.technologies} onChange={(event) => updateExperience(index, 'technologies', event.target.value)} placeholder="e.g. Java, Spring Boot" /></label>
                      <div className="mt-4 grid gap-4 sm:grid-cols-2">
                        <label className="block text-sm font-medium">From <input className="form-input mt-2" type="month" required value={experience.startDate} onChange={(event) => updateExperience(index, 'startDate', event.target.value)} /></label>
                        <label className="block text-sm font-medium">Until {!experience.currentRole && <span className="text-[#b24b38]">Required</span>} <input className="form-input mt-2" type="month" required={!experience.currentRole} disabled={experience.currentRole} value={experience.endDate} onChange={(event) => updateExperience(index, 'endDate', event.target.value)} /></label>
                      </div>
                      <label className="mt-4 flex items-center gap-2 text-sm"><input type="checkbox" checked={experience.currentRole} onChange={(event) => updateExperience(index, 'currentRole', event.target.checked)} /> I currently work here</label>
                    </fieldset>)}
                  </div>
                )}
              </section>

              <section className="border-t border-[#e7ece7] pt-8">
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div><h2 className="text-lg font-semibold">Projects <span className="text-sm font-normal text-[#718077]">Optional</span></h2><p className="mt-1 text-sm text-[#718077]">Add projects and the technologies you used.</p></div>
                  <button type="button" disabled={profile.projects.length >= 10} onClick={() => update('projects', [...profile.projects, { ...blankProject }])} className="rounded-xl border border-[#bdc9bf] px-4 py-2.5 text-sm font-semibold text-[#245d42] disabled:opacity-50">＋ Add project</button>
                </div>
                {profile.projects.length === 0 ? <p className="mt-4 rounded-2xl bg-[#f4f7f2] p-4 text-sm text-[#718077]">No projects added. You can leave this section empty.</p> : (
                  <div className="mt-5 space-y-4">
                    {profile.projects.map((project, index) => <fieldset key={index} className="rounded-2xl border border-[#dce5dc] p-4 md:p-5">
                      <div className="mb-4 flex items-center justify-between"><legend className="font-semibold">Project {index + 1}</legend><button type="button" onClick={() => update('projects', profile.projects.filter((_, itemIndex) => itemIndex !== index))} className="text-sm font-medium text-[#9b4e3f]">Remove</button></div>
                      <label className="block text-sm font-medium">Project name <span className="font-normal text-[#718077]">Optional</span><input className="form-input mt-2" maxLength={200} value={project.title} onChange={(event) => updateProject(index, 'title', event.target.value)} placeholder="Project title" /></label>
                      <label className="mt-4 block text-sm font-medium">Description <span className="font-normal text-[#718077]">Optional</span><textarea className="form-input mt-2" rows={3} maxLength={2000} value={project.description} onChange={(event) => updateProject(index, 'description', event.target.value)} placeholder="What does the project do?" /></label>
                      <label className="mt-4 block text-sm font-medium">Technologies <span className="font-normal text-[#718077]">Optional</span><input className="form-input mt-2" maxLength={1000} value={project.technologies} onChange={(event) => updateProject(index, 'technologies', event.target.value)} placeholder="e.g. React, TypeScript, PostgreSQL" /></label>
                    </fieldset>)}
                  </div>
                )}
              </section>

              {error && <p role="alert" className="rounded-xl bg-red-50 p-4 text-sm text-red-800">{error}</p>}
              {saved && <div role="status" className="flex flex-col items-start justify-between gap-3 rounded-2xl border border-[#cfe1d1] bg-[#edf6ee] p-4 sm:flex-row sm:items-center">
                <div><p className="font-semibold text-[#245d42]">Profile saved</p><p className="mt-1 text-sm text-[#53705a]">Your background is ready to use for founder discovery.</p></div>
                <button type="button" onClick={onDiscover} className="rounded-xl bg-[#245d42] px-4 py-2.5 text-sm font-semibold text-white">Find matching founders →</button>
              </div>}
              <div className="flex flex-wrap items-center gap-4 border-t border-[#e7ece7] pt-6">
                <button className="rounded-xl bg-[#245d42] px-5 py-3 font-semibold text-white disabled:opacity-60" disabled={saving}>{saving ? 'Saving profile…' : initialProfile ? 'Save changes' : 'Save profile'}</button>
                <span className="text-sm text-[#78857b]">Your profile is stored in this project’s PostgreSQL database.</span>
              </div>
            </form>
          )}
        </section>
      </div>
    </main>
  );
}
