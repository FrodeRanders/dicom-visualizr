export interface Field {
    id: string;
    tag: string;
    name: string;
    vr: string;
    value: string;
}
export interface Item {
    id: string;
    tag: string;
    name: string;
    item: number;
    fields: Field[];
    children: Item[];
}
export interface Report { name: string; type: string; root: Item }

export function index(root: Item) {
    const owners = new Map<string,Item>();
    const parents = new Map<Item,Item>();
    const entries = new Map<string,Item|Field>();
    function visit(node: Item) {
        owners.set(node.id,node);
        entries.set(node.id,node);
        for (const field of node.fields) {
            entries.set(field.id,field);
            owners.set(field.id,node);
        }
        for (const child of node.children) {
            parents.set(child,node);
            visit(child);
        }
    }
    visit(root);
    return {owners,parents,entries};
}

export function preview(node: Item) {
    return node.fields.find(f => f.name === 'CodeMeaning')?.value ||
        node.fields.find(f => f.name === 'ValueType')?.value ||
        node.fields.find(f => f.name === 'Modality')?.value ||
        node.fields.length + ' attributes';
}
