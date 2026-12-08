import {render, screen} from '@testing-library/react';
import {MemoryRouter, Outlet} from 'react-router-dom';
import {expect, it, vi} from 'vitest';
import App from './App';
vi.mock('./app/components/AppLayout', () => ({default: () => <Outlet/>}));
vi.mock('./features/applications/pages/ApplicationsPage', () => ({default: () => <h1>Tracker route</h1>}));
vi.mock('./features/applications/pages/HumanReviewControllerPage', () => ({default: () => <h1>Companion route</h1>}));
vi.mock('./features/questions/QuestionsPage', () => ({default: () => <h1>Questions route</h1>}));
vi.mock('./features/profile/pages/ApplicantProfilePage', () => ({default: () => <h1>Profile route</h1>}));
it.each([
 ['/applications', 'Tracker route'],
 ['/human-review-controller?applicationId=7', 'Companion route'],
 ['/approved-answers', 'Profile route'],
])('loads the existing route and preserves redirects: %s', async (path, heading) => {
 render(<MemoryRouter initialEntries={[path]}><App/></MemoryRouter>);
 expect(await screen.findByRole('heading', {name: heading})).toBeVisible();
 expect(screen.queryByText('Loading CareerOS…')).toBeNull();
});
