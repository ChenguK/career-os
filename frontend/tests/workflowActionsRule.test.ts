import {it,expect} from 'vitest';
import {readFileSync,readdirSync} from 'node:fs';
import path from 'node:path';
import ts from 'typescript';
// Enforce action-group naming across all source screens, rather than one controller.
it('workflow action groups are never redundant disclosures',()=>{
 const banned=/^(Edit preparation|Save for Later|Recovery options|Open employer application|Execution options|Editor tools|Other options|Change résumé|Add a new résumé|Manage résumé selection|Start over with a new draft|Use the basic CareerOS draft|Save this as reusable writing|Your previous writing)$/i;
 const violations:string[]=[];
 function walk(dir:string){for(const entry of readdirSync(dir,{withFileTypes:true})){const file=path.join(dir,entry.name);if(entry.isDirectory())walk(file);else if(file.endsWith('.tsx')&&!file.endsWith('.test.tsx')){const source=ts.createSourceFile(file,readFileSync(file,'utf8'),ts.ScriptTarget.Latest,true,ts.ScriptKind.TSX);function visit(node:ts.Node){if(ts.isJsxElement(node)&&node.openingElement.tagName.getText(source)==='summary'){const text=node.children.map(c=>ts.isJsxText(c)?c.text:'').join('').trim();if(banned.test(text))violations.push(`${file}: ${text}`);}ts.forEachChild(node,visit);}visit(source);}}}
 walk(path.resolve('src'));expect(violations).toEqual([]);
});
