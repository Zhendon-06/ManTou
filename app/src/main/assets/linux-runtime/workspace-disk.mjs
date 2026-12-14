export const PAGE_SIZE = 4096;
export const PAGE_COUNT = 65536;

// v86 accepts a block device with this interface. Disk contents are managed
// separately from the clean OS snapshot.
export class WorkspaceDisk {
    constructor(readPage = async () => new Uint8Array(PAGE_SIZE), fail = () => {}) {
        this.byteLength = PAGE_COUNT * PAGE_SIZE;
        this.readPage = readPage;
        this.fail = fail;
        this.pages = new Map();
        this.dirty = new Map();
    }

    load() { this.onload(); }
    get_state() { return []; }
    set_state() {}

    get_from_cache(offset, count) {
        const first = Math.floor(offset / PAGE_SIZE);
        const last = Math.floor((offset + count - 1) / PAGE_SIZE);
        const bytes = new Uint8Array(count);
        for (let index = first; index <= last; index++) {
            const page = this.pages.get(index);
            if (!page) return undefined;
            const start = Math.max(offset, index * PAGE_SIZE);
            const end = Math.min(offset + count, (index + 1) * PAGE_SIZE);
            bytes.set(page.subarray(start - index * PAGE_SIZE, end - index * PAGE_SIZE), start - offset);
        }
        return bytes;
    }

    async prepare(offset, count) {
        if (offset < 0 || count < 1 || offset + count > this.byteLength) {
            throw new Error("Linux disk access out of bounds");
        }
        const first = Math.floor(offset / PAGE_SIZE);
        const last = Math.floor((offset + count - 1) / PAGE_SIZE);
        for (let index = first; index <= last; index++) {
            if (!this.pages.has(index)) {
                const page = await this.readPage(index);
                if (page.length !== PAGE_SIZE) throw new Error("Invalid Linux disk page");
                this.pages.set(index, page);
            }
        }
    }

    get(offset, count, done) {
        this.prepare(offset, count).then(() => done(this.get_from_cache(offset, count))).catch(this.fail);
    }

    get_and_cache(offset, count, done) { this.get(offset, count, done); }

    set(offset, bytes, done) {
        this.prepare(offset, bytes.length).then(() => {
            for (let position = 0; position < bytes.length;) {
                const address = offset + position;
                const index = Math.floor(address / PAGE_SIZE);
                const within = address % PAGE_SIZE;
                const count = Math.min(PAGE_SIZE - within, bytes.length - position);
                const page = this.pages.get(index);
                page.set(bytes.subarray(position, position + count), within);
                this.dirty.set(index, page);
                position += count;
            }
            done();
        }).catch(this.fail);
    }
}
