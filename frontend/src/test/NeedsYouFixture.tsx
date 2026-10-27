// Isolated headed-browser entry; production controller and queue, controlled API only.
import {createRoot} from 'react-dom/client';
import {BrowserRouter} from 'react-router-dom';
import NeedsYouQueue from '../features/applications/components/NeedsYouQueue';
import HumanReviewControllerPage from '../features/applications/pages/HumanReviewControllerPage';
import '../index.css';
if(!['/__needs-you','/human-review-controller'].includes(location.pathname))throw new Error('Isolated fixture only');
createRoot(document.getElementById('root')!).render(<BrowserRouter>{location.pathname==='/__needs-you'?<NeedsYouQueue onClose={()=>{}} onReview={id=>{location.href=`/human-review-controller?applicationId=${id}`;}}/>:<HumanReviewControllerPage/>}</BrowserRouter>);
