import {defineConfig} from 'vite';
import {svelte} from '@sveltejs/vite-plugin-svelte';

export default defineConfig({
    plugins: [svelte()],
    build: {
        outDir: '../target/web',
        emptyOutDir: true,
        modulePreload: false,
        rollupOptions: {output: {entryFileNames:'assets/app.js', assetFileNames:'assets/app.[ext]'}}
    }
});
