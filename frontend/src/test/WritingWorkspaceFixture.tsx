// Controlled browser fixture only; no production route or employer access.
import {createRoot} from 'react-dom/client';
import WritingWorkspace from '../features/applications/components/WritingWorkspace';
import '../index.css';
if(window.location.pathname!=='/__writing')throw new Error('Isolated writing fixture only');
createRoot(document.getElementById('root')!).render(<WritingWorkspace applicationId={700000} taskId={700001} onReady={()=>{document.body.dataset.complete='true';}}/>);
