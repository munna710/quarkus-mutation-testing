import { QwcHotReloadElement, html, css } from 'qwc-hot-reload-element';
import { JsonRpc } from 'jsonrpc';
import { notifier } from 'notifier';
import { columnBodyRenderer } from '@vaadin/grid/lit.js';
import '@vaadin/grid';
import '@vaadin/grid/vaadin-grid-sort-column.js';
import '@vaadin/button';
import '@vaadin/icon';
import '@vaadin/progress-bar';
import 'qui-badge';

const RESULTS = {
    KILLED: { label: 'Killed', level: 'success' },
    SURVIVED: { label: 'Survived', level: 'error' },
    UNDECIDED: { label: 'Undecided', level: 'warning' },
    NO_COVERAGE: { label: 'No coverage', level: 'warning' },
    NOT_RUN: { label: 'Not run', level: 'contrast' },
    NOT_SWITCHED: { label: 'Not switched', level: 'contrast' },
    SUPPRESSED: { label: 'Suppressed', level: 'contrast' }
};

const PRIMITIVES = {
    B: 'byte', C: 'char', D: 'double', F: 'float', I: 'int', J: 'long', S: 'short', Z: 'boolean'
};

/**
 * The parameter types of a method descriptor without their packages, which tell overloads apart.
 */
function parameterTypes(descriptor) {
    const types = [];
    let at = 1;
    while (at < descriptor.length && descriptor[at] !== ')') {
        let dimensions = 0;
        while (descriptor[at] === '[') {
            dimensions++;
            at++;
        }
        let type;
        if (descriptor[at] === 'L') {
            const end = descriptor.indexOf(';', at);
            const name = descriptor.substring(at + 1, end);
            type = name.substring(name.lastIndexOf('/') + 1).replaceAll('$', '.');
            at = end + 1;
        } else {
            type = PRIMITIVES[descriptor[at]];
            at++;
        }
        types.push(type + '[]'.repeat(dimensions));
    }
    return types.join(', ');
}

/**
 * The name of a class, or of a test, without the package of the class. A sentence is left as it is.
 */
function withoutPackage(name) {
    if (name.includes(' ')) {
        return name;
    }
    const method = name.indexOf('#');
    return name.substring(name.lastIndexOf('.', method < 0 ? name.length : method) + 1);
}

/**
 * This component lists the annotation mutants of the application with the result of the last run of the tests.
 */
export class QwcMutationTestingMutants extends QwcHotReloadElement {

    jsonRpc = new JsonRpc(this);

    static styles = css`
        :host {
            display: flex;
            flex-direction: column;
            gap: 10px;
            height: 100%;
        }
        .top-bar {
            display: flex;
            align-items: center;
            justify-content: space-between;
            padding: 0 10px;
        }
        .actions {
            display: flex;
            gap: 10px;
        }
        .mutants {
            flex: 1;
        }
        code {
            font-size: 85%;
        }
        .place {
            color: var(--lumo-contrast-50pct);
        }
        qui-badge {
            white-space: nowrap;
        }
        .detail {
            overflow-wrap: anywhere;
        }
        vaadin-button {
            cursor: pointer;
        }
    `;

    static properties = {
        _lastRun: { state: true },
        _running: { state: true },
        _runningMutant: { state: true }
    };

    constructor() {
        super();
        this._lastRun = null;
        this._running = false;
        this._runningMutant = null;
    }

    connectedCallback() {
        super.connectedCallback();
        this.hotReload();
    }

    hotReload() {
        this.jsonRpc.getMutants().then(response => {
            this._lastRun = response.result;
        });
    }

    render() {
        if (!this._lastRun) {
            return html`<vaadin-progress-bar indeterminate></vaadin-progress-bar>`;
        }
        return html`
            <div class="top-bar">
                <span>${this._renderLastRun()}</span>
                <div class="actions">
                    <vaadin-button theme="small primary" ?disabled="${this._running}" @click="${() => this._run()}">
                        <vaadin-icon icon="font-awesome-solid:play" slot="prefix"></vaadin-icon>
                        Run the mutants
                    </vaadin-button>
                    <vaadin-button theme="small" @click="${() => this.hotReload()}">
                        <vaadin-icon icon="font-awesome-solid:rotate" slot="prefix"></vaadin-icon>
                        Refresh
                    </vaadin-button>
                </div>
            </div>
            ${this._running ? html`<vaadin-progress-bar indeterminate></vaadin-progress-bar>` : ''}
            <vaadin-grid .items="${this._lastRun.mutants}" class="mutants" theme="no-border row-stripes wrap-cell-content">
                <vaadin-grid-sort-column header="Result" path="result" width="10em" flex-grow="0"
                    ${columnBodyRenderer(this._renderResult, [])}>
                </vaadin-grid-sort-column>
                <vaadin-grid-sort-column header="Class" path="className" auto-width flex-grow="0"
                    ${columnBodyRenderer(this._renderClass, [])}>
                </vaadin-grid-sort-column>
                <vaadin-grid-sort-column header="Method" path="methodName" auto-width flex-grow="0"
                    ${columnBodyRenderer(this._renderMethod, [])}>
                </vaadin-grid-sort-column>
                <vaadin-grid-sort-column header="Annotation" path="annotation" auto-width flex-grow="0"
                    ${columnBodyRenderer(this._renderAnnotation, [])}>
                </vaadin-grid-sort-column>
                <vaadin-grid-column header="Detail" flex-grow="1"
                    ${columnBodyRenderer(this._renderDetail, [])}>
                </vaadin-grid-column>
                <vaadin-grid-column width="7em" flex-grow="0"
                    ${columnBodyRenderer((mutant) => this._renderActions(mutant), [this._running])}>
                </vaadin-grid-column>
            </vaadin-grid>`;
    }

    /**
     * The answer comes when all the tests are over. A run that could not start writes no report, so the time
     * of the report tells whether there are new results.
     */
    _run() {
        this._executeRun(() => this.jsonRpc.runMutants(), null);
    }

    _runMutant(mutant) {
        this._executeRun(() => this.jsonRpc.runMutant({ mutant: mutant.name }), mutant.name);
    }

    _executeRun(call, runningMutant) {
        const before = this._lastRun.writtenAt;
        this._running = true;
        this._runningMutant = runningMutant;
        call().then(response => {
            if (!response.result) {
                notifier.showErrorMessage('The tests cannot be run from here.');
                return;
            }
            this._lastRun = response.result;
            if (response.result.writtenAt === before) {
                notifier.showWarningMessage('The run wrote no report. The log says what happened to the tests.');
            }
        }).catch(() => {
            notifier.showErrorMessage('The run of the tests failed. The log says why.');
        }).finally(() => {
            this._running = false;
            this._runningMutant = null;
        });
    }

    _renderLastRun() {
        if (this._running) {
            return this._runningMutant
                ? html`The tests are running with one mutant. The result comes when they are over.`
                : html`The tests are running with the mutants. The results come when all of them are over.`;
        }
        if (!this._lastRun.writtenAt) {
            return html`No run of the tests tried the mutants yet. Run them here, or run the tests with
                <code>quarkus.mutation-testing.enabled=true</code>.`;
        }
        return html`Results of the run of the tests that ended at
            ${new Date(this._lastRun.writtenAt).toLocaleString()}.`;
    }

    _renderResult(mutant) {
        const result = RESULTS[mutant.result];
        if (!result) {
            return html`<qui-badge small><span>Not tried yet</span></qui-badge>`;
        }
        return html`<qui-badge level="${result.level}" small><span>${result.label}</span></qui-badge>`;
    }

    _renderClass(mutant) {
        return html`<code title="${mutant.className}">${mutant.className.substring(mutant.className.lastIndexOf('.') + 1)}</code>`;
    }

    _renderMethod(mutant) {
        const method = `${mutant.methodName}(${parameterTypes(mutant.methodDescriptor)})`;
        return html`<code title="${method}">${method}</code>`;
    }

    _renderAnnotation(mutant) {
        const name = mutant.annotation.substring(mutant.annotation.lastIndexOf('.') + 1);
        return html`<code title="${mutant.annotation}">@${name}</code>
            ${mutant.parameterIndex < 0 ? '' : html`<span class="place"> on parameter ${mutant.parameterIndex}</span>`}`;
    }

    _renderDetail(mutant) {
        if (!mutant.detail) {
            return html``;
        }
        return html`<span class="detail" title="${mutant.detail}">${mutant.detail.split('; ').map(withoutPackage).join(', ')}</span>`;
    }

    _renderActions(mutant) {
        if (mutant.result === 'NOT_SWITCHED' || mutant.result === 'SUPPRESSED') {
            return html``;
        }
        return html`<vaadin-button theme="small tertiary-inline" ?disabled="${this._running}"
                @click="${() => this._runMutant(mutant)}">
            <vaadin-icon icon="font-awesome-solid:play" slot="prefix"></vaadin-icon>
            Run
        </vaadin-button>`;
    }
}
customElements.define('qwc-mutation-testing-mutants', QwcMutationTestingMutants);
