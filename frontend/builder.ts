import type {Item,Field,index} from './model';

type Model = ReturnType<typeof index>;

function literal(value:string) {
    if (!value.includes("'")) return "'" + value + "'";
    if (!value.includes('"')) return '"' + value + '"';
    return "concat(" + value.split("'").map(s => "'"+s+"'").join(", \"'\", ") + ")";
}

// Preserve item identity while combining predicates. Two fields on one item
// must match together, even when siblings have identical DICOM keywords.
export function expression(model:Model, target:Item, fields:Field[]) {
    const own = new Map<Item,string[]>();
    const branches = new Map<Item,Set<Item>>();
    const ancestors = new Set<Item>();
    for (let n:Item|undefined=target; n; n=model.parents.get(n)) ancestors.add(n);
    function link(from:Item,to:Item) {
        if (!branches.has(from)) branches.set(from,new Set());
        branches.get(from)!.add(to);
    }
    for (const f of fields) {
        const owner = model.owners.get(f.id)!;
        if (!own.has(owner)) own.set(owner,[]);
        own.get(owner)!.push('@'+f.name+'='+literal(f.value));
        let common = owner;
        while (!ancestors.has(common)) {
            const parent = model.parents.get(common)!;
            link(parent,common);
            common = parent;
        }
        for (let n=target; n!==common;) {
            const parent = model.parents.get(n)!;
            link(n,parent);
            n = parent;
        }
    }
    function clauses(node:Item):string[] {
        const terms = [...(own.get(node) || [])];
        for (const next of branches.get(node) || []) {
            const sub = clauses(next);
            if (model.parents.get(node) === next) {
                terms.push(...sub.map(term => '../'+term));
            } else {
                if (!next.name) throw new Error('Cannot address a sequence without a DICOM keyword.');
                terms.push(next.name+'['+sub.join(' and ')+']');
            }
        }
        return terms;
    }
    const terms = clauses(target);
    return '//'+target.name+(terms.length?'[\n  '+terms.join(' and\n  ')+'\n]':'');
}
