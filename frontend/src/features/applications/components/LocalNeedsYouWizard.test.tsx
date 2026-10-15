import {render,screen} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {expect,it,vi} from 'vitest';
import LocalNeedsYouPanel from './LocalNeedsYouPanel';
import {getQuestionReview,type ReviewPacket} from '../../questions/questionReviewApi';
vi.mock('../../questions/questionReviewApi',()=>({getQuestionReview:vi.fn(),saveReviewAnswer:vi.fn(),approveReviewAnswer:vi.fn(),skipReviewQuestion:vi.fn()}));
vi.mock('../api/applicationsApi',()=>({reconcileNeedsYouPacket:vi.fn().mockResolvedValue({applicationId:9354,company:'Synthetic Turquoise',role:'Engineer',items:[],errors:[],remainingPreparationBlockers:['Duplicate question listing'],jobContext:{fullText:'Complete job description'},coverLetter:{selected:true,ready:true,materialId:923,deliveryFilename:'Selected.pdf'}}),getNeedsYouPacket:vi.fn(),submitNeedsYouPacket:vi.fn(),saveHumanCoverLetter:vi.fn(),saveHumanReviewTask:vi.fn(),writingArtifactDownloadUrl:vi.fn()}));
vi.mock('./ResumeSelection',()=>({default:()=> <p>Résumé manager</p>}));
vi.mock('./WritingArtifactDownload',()=>({default:()=> <p>Cover letter manager</p>}));
it('uses the current controller wizard and a keyboard-operable review action without opening a tab',async()=>{
 const packet:ReviewPacket={applicationId:9354,company:'Synthetic Turquoise',role:'Engineer',items:[{externalId:'one',fingerprint:'a'.repeat(64),questionId:1,questionText:'Synthetic Boolean question?',answerType:'BOOLEAN',required:true,context:null,options:[],state:'UNANSWERED',answer:null,reason:'Review required'}],approved:0,skipped:0,unresolved:1,historicalUncertain:true};
 vi.mocked(getQuestionReview).mockResolvedValue(packet);const open=vi.spyOn(window,'open'),onActive=vi.fn();const user=userEvent.setup();render(<LocalNeedsYouPanel applicationId={9354} onClose={vi.fn()} onQuestionReviewChange={onActive}/>);
 expect(await screen.findByRole('heading',{name:'Synthetic Boolean question?'})).toBeVisible();expect(onActive).toHaveBeenCalledWith(true);expect(screen.queryByText('Résumé manager')).toBeNull();expect(screen.queryByText('Cover letter manager')).toBeNull();expect(screen.queryByText('Complete job description')).toBeNull();expect(screen.queryByText('Duplicate question listing')).toBeNull();
 await user.click(screen.getByRole('button',{name:'Return to preparation'}));expect(screen.getByRole('status')).toHaveTextContent('0 of 1 questions approved · 1 questions need review');const review=screen.getByRole('button',{name:'Review questions'});review.focus();await user.keyboard('{Enter}');expect(screen.getByRole('heading',{name:'Current Step: Application Questions'})).toBeVisible();expect(open).not.toHaveBeenCalled();
});
