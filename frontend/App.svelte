<script lang="ts">
    import {expression} from './builder';
    import {onMount, tick} from 'svelte';
    import {hierarchy, tree} from 'd3-hierarchy';
    import {index, preview, type Item, type Report, type Field} from './model';

    const snapshot = document.getElementById('snapshot')?.textContent;
    const token = location.hash.slice(1);
    let report = $state.raw<Report>();
    let selected = $state.raw<Item>();
    let model = $derived(report && index(report.root));
    let collapsed = $state.raw(new Set<string>());
    let matches = $state.raw<string[]>([]);
    let marked = $derived(new Set(matches.map(id => model?.owners.get(id)?.id)));
    let position = $state(0);
    let mode = $state(snapshot ? 'Search' : 'XPath');
    let query = $state('');
    let error = $state('');
    let busy = $state(false);
    let searched = $state(false);
    let input = $state<HTMLInputElement>()!;
    let target = $state.raw<Item>();
    let criteria = $state.raw<Field[]>([]);
    let evidence = $derived(new Set(criteria.map(f => model?.owners.get(f.id))));
    let generated = $state('');
    let checks = $state.raw<number[]>([]);
    let folder = $state<HTMLInputElement>()!;
    let files = $state.raw<File[]>([]);
    let directory = $state.raw<File>();
    const basename = (s:string) => s.replaceAll('\\','/').replaceAll(', ','/').toUpperCase();
    function referenced(value:string) {
        const name = basename(value.replace(/, *$/, ''));
        return files.find(file => basename(file.webkitRelativePath.split('/').slice(1).join('/')) === name);
    }
    function openFolder() {
        const list = Array.from(folder.files || []);
        folder.value = '';
        const dir = list.find(f => f.webkitRelativePath.split('/').length === 2 && f.name.toUpperCase()==='DICOMDIR');
        if (!dir) {error='Choose a folder containing DICOMDIR at its root.';return;}
        directory = dir;
        files = list;
        void load(dir);
    }
    function build(anchor:Item, fields:Field[]) {
        if (!model || busy) return;
        reset();
        try {
            generated = expression(model,anchor,fields);
            target = anchor;
            criteria = fields;
            if (!snapshot) query = generated;
            if (!snapshot) mode = 'XPath';
        } catch {error='This sequence has no DICOM keyword.';}
    }
    function clearBuilder() {
        target = undefined;
        criteria = [];
    }
    function condition(f:Field) {
        if (target) build(target,criteria.includes(f)?criteria.filter(v => v!==f):[...criteria,f]);
    }
    let viewport = $state<HTMLElement>()!;
    let route = $derived.by(() => {
        const path = new Set<Item>();
        if (target && model) {
            for (const owner of evidence) {
                if (!owner) continue;
                const lineage = new Set<Item>();
                for (let n:Item|undefined=target; n; n=model.parents.get(n)) lineage.add(n);
                let common = owner;
                while (!lineage.has(common)) {
                    path.add(common);
                    common = model.parents.get(common)!;
                }
                for (let n=target; n!==common; n=model.parents.get(n)!) path.add(n);
            }
        }
        return path;
    });
    let width = $state(0), height = $state(0);
    let x = $state(0), y = $state(0), zoom = $state(1);
    let drag: {x:number,y:number} | undefined;
    let nodes = $derived.by(() => {
        if (!report) return [];
        const root = hierarchy(report.root, n => collapsed.has(n.id) ? [] : n.children);
        return tree<Item>().nodeSize([100, 274])(root).descendants();
    });
    let trail = $derived.by(() => {
        const path: Item[] = [];
        for (let n = selected; n; n = model?.parents.get(n)) path.unshift(n);
        return path;
    });

    async function request(path:string, body?:string|File) {
        const headers = new Headers({Authorization:'Bearer ' + token});
        if (body instanceof File) headers.set('X-File-Name',encodeURIComponent(body.name));
        const response = await fetch('/api/' + path,{method:body === undefined?'GET':'POST',headers,body});
        if (!response.ok) throw new Error();
        return response.json();
    }

    async function load(file?:File, example=false) {
        if (busy) return;
        busy = true;
        error = '';
        try {
            const next: Report = snapshot ? JSON.parse(new TextDecoder().decode(
                Uint8Array.from(atob(snapshot), c => c.charCodeAt(0)))) :
                await request(file?'open':example?'example':'document',file ?? (example?'':undefined));
            report = next;
            selected = next.root;
            clearBuilder();
            reset();
            query = '';
            if (!file || !files.includes(file)) { files = []; directory = undefined; }
            const hidden = new Set<string>();
            hierarchy(next.root).each(n => { if (n.depth === 2 && n.children) hidden.add(n.data.id); });
            collapsed = hidden;
            await tick();
            fit();
        } catch { error = file ? 'Cannot read this DICOM dataset.' : 'Cannot open document. Check the launch URL.'; }
        finally { busy = false; }
    }
    onMount(() => { void load(); });

    function reset() {
        checks = [];
        matches = [];
        searched = false;
        position = 0;
        error = '';
    }
    async function run() {
        if (!model || busy || !query.trim()) return;
        reset();
        busy = true;
        try {
            const term = query.trim().toLowerCase();
            matches = mode === 'XPath' ? await request('query',query) :
                [...model.entries.values()].filter(e =>
                    [e.tag,e.name,'value' in e ? e.value : ''].join(' ').toLowerCase().includes(term)
                ).map(e => e.id);
            if (target && query === generated && mode === 'XPath') {
                const counts:number[] = [];
                for (const field of criteria) {
                    const ids:string[] = await request('query',expression(model,target,[field]));
                    counts.push(ids.length);
                }
                checks = counts;
            }
            searched = true;
            if (matches.length) await jump(0);
        } catch { error = 'Enter a valid DICOM XPath selecting elements or attributes.'; }
        finally { busy = false; }
    }

    async function jump(delta:number) {
        position = (position + delta + matches.length) % matches.length;
        const id = matches[position];
        const node = model?.owners.get(id);
        if (!node) return;
        const next = new Set(collapsed);
        for (let n = model?.parents.get(node); n; n = model?.parents.get(n)) next.delete(n.id);
        collapsed = next;
        selected = node;
        await tick();
        const point = nodes.find(n => n.data === node);
        if (point) {
            zoom = Math.max(.85,zoom);
            x = width/2 - (point.y+110)*zoom;
            y = height/2 - point.x*zoom;
        }
        document.getElementById(id)?.scrollIntoView({block:'nearest'});
    }

    function fit() {
        if (!nodes.length) return;
        width = viewport.clientWidth;
        height = viewport.clientHeight;
        let low = Infinity, high = -Infinity, right = 0;
        for (const n of nodes) {
            low = Math.min(low,n.x-38);
            high = Math.max(high,n.x+38);
            right = Math.max(right,n.y+220);
        }
        zoom = Math.max(.1,Math.min(1.15,(width-64)/right,(height-64)/(high-low)));
        x = (width-right*zoom)/2;
        y = (height-(high+low)*zoom)/2;
    }
    function scale(factor:number, cx=width/2, cy=height/2) {
        const next = Math.min(3,Math.max(.1,zoom*factor));
        x = cx-(cx-x)*next/zoom;
        y = cy-(cy-y)*next/zoom;
        zoom = next;
    }
    function toggle(n:Item) {
        const next = new Set(collapsed);
        if (!next.delete(n.id)) next.add(n.id);
        collapsed = next;
        selected = n;
    }
</script>

<header>
    <svg width="32" height="32" viewBox="0 0 32 32" aria-hidden="true">
        <path d="M6 16H16V6H26M16 16V26H26" fill="none" stroke="#52dabd" stroke-width="2"/>
        {#each [[6,16],[26,6],[26,26]] as p}<circle cx={p[0]} cy={p[1]} r="4" fill="#52dabd"/>{/each}
    </svg>
    <strong>DICOM <b>Visualizr</b></strong>
    <span class="filename">{report?.name || 'Opening…'}</span>
    {#if !snapshot}
        <input hidden type="file" bind:this={input} onchange={() => {
            if (input.files?.length) void load(input.files[0]);
            input.value = '';
        }}/>
        <input hidden type="file" multiple webkitdirectory bind:this={folder} onchange={openFolder}/>
        {#if directory}
            <button disabled={busy} onclick={() => load(directory)}>DICOMDIR</button>
        {/if}
        <button disabled={busy} onclick={() => folder.click()}>Folder</button>
        <button disabled={busy} onclick={() => load(undefined,true)}>Example</button>
        <button disabled={busy} class="accent" onclick={() => input.click()}>Open file</button>
    {:else}<span>Offline snapshot</span>{/if}
</header>

<form onsubmit={e => {e.preventDefault(); void run();}}>
    {#if !snapshot}
        <select aria-label="Query mode" disabled={busy} bind:value={mode} onchange={() => {reset();clearBuilder();query='';}}>
            <option>XPath</option><option>Search</option>
        </select>
    {/if}
    <textarea rows={Math.min(7,query.split('\n').length)} aria-label="Query" disabled={busy} bind:value={query} oninput={reset}
        placeholder={mode==='XPath'?'//ConceptCodeSequence/@CodeValue':'Find a tag, keyword or value'}></textarea>
    {#if searched}
        <span>{matches.length ? (position+1)+' / '+matches.length : 'No matches'}</span>
        {#if matches.length}
            <button type="button" aria-label="Previous match" onclick={() => jump(-1)}>‹</button>
            <button type="button" aria-label="Next match" onclick={() => jump(1)}>›</button>
        {/if}
    {/if}
    <button class="primary" disabled={busy || !query.trim()}>{busy?'Working…':'Run'}</button>
</form>
{#if target}
    <div class="builder">
        {#if snapshot}<textarea aria-label="Generated XPath" readonly value={generated}></textarea>{/if}
        <strong>Target · {target.name} #{target.item}</strong>
        {#each criteria as f,i}
            <button disabled={busy || (!snapshot && generated!==query)} title="Remove condition" onclick={() => condition(f)}>{f.name} = {f.value} ×</button>
            {#if checks[i] !== undefined}<span>{checks[i]} alone</span>{/if}
        {:else}
            Select an attribute in the inspector to add a condition.
        {/each}
        {#if snapshot}
            <button onclick={() => navigator.clipboard.writeText(generated)}>Copy XPath</button>
        {:else if generated !== query}
            <button onclick={() => build(target!,criteria)}>Restore generated XPath</button>
        {/if}
        <button disabled={busy} onclick={clearBuilder}>Detach</button>
    </div>
{/if}
{#if error}<div class="error" role="alert">{error}</div>{/if}
<main>
    <section bind:this={viewport} bind:clientWidth={width} bind:clientHeight={height}>
        <svg class="canvas" role="group" aria-label="Dataset hierarchy"
            onwheel={e => {
                e.preventDefault();
                const box = e.currentTarget.getBoundingClientRect();
                scale(Math.exp(-e.deltaY*.002),e.clientX-box.left,e.clientY-box.top);
            }}
            onpointerdown={e => {
                if (e.target !== e.currentTarget) return;
                e.currentTarget.setPointerCapture(e.pointerId);
                drag = {x:e.clientX-x,y:e.clientY-y};
            }}
            onpointermove={e => {if (drag) {x=e.clientX-drag.x; y=e.clientY-drag.y;}}}
            onlostpointercapture={() => drag=undefined}>
            <g transform={'translate('+x+','+y+') scale('+zoom+')'}>
                {#each nodes as n}
                    {#if n.parent}
                        <path class:route={route.has(n.data)} d={'M'+(n.parent.y+220)+' '+n.parent.x+' C'+(n.y-27)+' '+n.parent.x+' '+(n.y-27)+' '+n.x+' '+n.y+' '+n.x}/>
                    {/if}
                {/each}
                {#each nodes as n (n.data.id)}
                    {@const item = n.data}
                    <foreignObject x={n.y-3} y={n.x-40} width="226" height="80">
                        <div class="card" class:anchor={item===target} class:evidence={evidence.has(item)} class:active={item===selected} class:found={marked.has(item.id)}>
                            <button class="label" onclick={() => selected=item}>
                                <small>{item.tag || 'ROOT'} {item.item ? ' · #'+item.item : ''}</small>
                                <strong title={item.name}>{item.name || 'Private sequence'}</strong>
                                <span>{preview(item)}</span>
                            </button>
                            {#if item.children.length}
                                <button class="toggle" aria-expanded={!collapsed.has(item.id)} aria-label={'Toggle '+item.name}
                                    onclick={() => toggle(item)}>{collapsed.has(item.id)?'+':'−'}</button>
                            {/if}
                        </div>
                    </foreignObject>
                {/each}
            </g>
        </svg>
        <nav>
            <button aria-label="Zoom out" onclick={() => scale(.8)}>−</button>
            <span>{Math.round(zoom*100)}%</span>
            <button aria-label="Zoom in" onclick={() => scale(1.25)}>+</button>
            <button onclick={fit}>Fit</button>
            <button onclick={() => window.print()}>Print</button>
        </nav>
    </section>
    <aside>
        {#if selected}
            <small>ATTRIBUTE INSPECTOR</small>
            <h2>{selected.item ? selected.name+' #'+selected.item : report?.type}</h2>
            <div class="trail">
                {#each trail as n}
                    <button onclick={() => selected=n}>{n.name}{n.item?' ['+n.item+']':''}</button>
                {/each}
            </div>
            {#if selected.item && selected.name}
                <div class="row"><button disabled={busy} onclick={() => build(selected!,[])}>Start XPath here</button></div>
            {/if}
            {#each selected.fields as field}
                <article id={field.id} class:hit={matches.includes(field.id)} class:current={matches[position]===field.id}>
                    <small>{field.tag} · {field.vr}</small>
                    <strong>{field.name || 'Unknown attribute'}</strong>
                    <div>{field.value || '—'}</div>
                </article>
            {/each}
            {#each selected.children as child}
                <button class="child" onclick={() => selected=child}>{child.name} [{child.item}] →</button>
            {/each}
        {/if}
    </aside>
</main>
