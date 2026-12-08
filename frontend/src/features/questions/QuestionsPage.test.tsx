import {render,screen} from '@testing-library/react';
import {MemoryRouter,Route,Routes,useLocation} from 'react-router-dom';
import {expect,it,vi} from 'vitest';
import QuestionsPage from './QuestionsPage';
vi.mock('./ApplicationQuestionWizard',()=>({default:({applicationId}:{applicationId:number})=><p>Application-specific review {applicationId}</p>}));
function Destination(){const location=useLocation();return <p>Profile section {location.hash}</p>;}
it('redirects reusable-answer bookmarks to the Profile answer section',async()=>{window.history.replaceState({},'','/questions');render(<MemoryRouter initialEntries={['/questions']}><Routes><Route path='/questions' element={<QuestionsPage/>}/><Route path='/profile' element={<Destination/>}/></Routes></MemoryRouter>);expect(await screen.findByText('Profile section #answers')).toBeVisible();});
it('preserves application-specific question links',()=>{window.history.replaceState({},'','/questions?applicationId=14945');render(<MemoryRouter><QuestionsPage/></MemoryRouter>);expect(screen.getByText('Application-specific review 14945')).toBeVisible();window.history.replaceState({},'','/');});
