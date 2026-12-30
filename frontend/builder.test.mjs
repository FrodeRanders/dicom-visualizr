import {test} from 'node:test';
import assert from 'node:assert/strict';
import {build} from 'esbuild';

const bundle = await build({
    stdin:{contents:"export * from './builder'; export * from './model'", resolveDir:process.cwd()},
    bundle:true, write:false, format:'esm'
});
const {index,expression} = await import('data:text/javascript;base64,'+Buffer.from(bundle.outputFiles[0].contents).toString('base64'));

function item(id,name,fields=[],children=[]) { return {id,name,fields,children}; }
const side = {id:'a',name:'CodeValue',value:'R'};
const scheme = {id:'b',name:'CodingSchemeDesignator',value:'99DEMO'};
const value = {id:'c',name:'CodeValue',value:'DENSITY'};
const target = item('t','ConceptCodeSequence',[value]);
const sibling = item('s','ConceptNameCodeSequence',[side,scheme]);
const report = item('r','Dataset',[],[item('p','ContentSequence',[],[target,sibling])]);
const model = index(report);
test('combine attributes on the same sibling and constrain the target',()=>{
    assert.equal(expression(model,target,[side,scheme,value]),
        "//ConceptCodeSequence[\n  @CodeValue='DENSITY' and\n  ../ConceptNameCodeSequence[@CodeValue='R' and @CodingSchemeDesignator='99DEMO']\n]");
});
test('encode both quote characters without turning values into XPath operations',()=>{
    assert.equal(expression(model,target,[{...value,value:`a'b"c`}]),
        `//ConceptCodeSequence[\n  @CodeValue=concat('a', "'", 'b"c')\n]`);
});
