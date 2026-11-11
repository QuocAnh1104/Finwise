import { useText } from '../accountState';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { adminDate } from '../admin';
import type { ChatbotConfig } from '../admin';
import { apiPut } from '../api';
import { AdminError, AdminHeading, AdminLoad, AdminTitle } from '../components/AdminUi';
import { BankIcon } from '../components/bankingUi';
import { useSectionData } from '../sectionC';

export default function AdminChatbotConfigPage() {
    const tr = useText();
    const [revision, setRevision] = useState(0);
    const [notice, setNotice] = useState('');
    const result = useSectionData<{ data: ChatbotConfig }>('/admin/chatbot-config', revision);
    const reload = () => setRevision((value) => value + 1);
    return <>
        <Link className="bank-text-link e-back" to="/admin/rag"><BankIcon name="eBack" />{tr("Nội dung RAG")}</Link>
        <AdminHeading title={tr("Cấu hình chatbot")} description={tr("Thiết lập mô hình, hướng dẫn trả lời và tham số truy xuất tài liệu")} />
        <AdminLoad result={result} label={tr("Đang tải cấu hình…")} retry={reload} />
        {notice && <p className="bank-income" role="status">{tr(notice)}</p>}
        {result?.data && <ConfigForm config={result.data.data} reload={reload} saved={() => { setNotice(tr("Đã lưu cấu hình chatbot.")); reload(); }} />}
    </>;
}
function ConfigForm({ config, reload, saved }: { config: ChatbotConfig; reload: () => void; saved: () => void }) {
    const tr = useText();
    const [model, setModel] = useState(config.llmModel);
    const [prompt, setPrompt] = useState(config.promptTemplate);
    const [confidence, setConfidence] = useState(String(config.confidenceThreshold));
    const [topK, setTopK] = useState(String(config.retrievalTopK));
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState('');
    const [conflict, setConflict] = useState(false);
    async function save() {
        setError(''); setConflict(false);
        const confidenceThreshold = Number(confidence);
        const retrievalTopK = Number(topK);
        if (!prompt.includes('{{user_context}}') || !prompt.includes('{{retrieved_chunks}}')) {
            setError('Mẫu prompt cần có {{user_context}} và {{retrieved_chunks}}.'); return;
        }
        if (!confidence || !Number.isFinite(confidenceThreshold) || confidenceThreshold < 0 || confidenceThreshold > 1
            || !Number.isInteger(retrievalTopK) || retrievalTopK < 1 || retrievalTopK > 20) {
            setError('Ngưỡng tin cậy từ 0 đến 1, số đoạn truy xuất là số nguyên từ 1 đến 20.'); return;
        }
        setBusy(true);
        try {
            const result = await apiPut('/admin/chatbot-config', { llmModel: model, promptTemplate: prompt, confidenceThreshold, retrievalTopK, expectedVersion: config.version });
            if (result.status !== 200) {
                setConflict(result.status === 409);
                throw new Error(result.body?.error?.message ?? 'Không lưu được cấu hình.');
            }
            saved();
        } catch (e) { setError((e as Error).message); }
        finally { setBusy(false); }
    }
    return <form className="bank-card bank-stack h-config-form" noValidate onSubmit={(event) => { event.preventDefault(); if (!busy) void save(); }}>
        <AdminTitle icon="hChat">{tr("Tham số chatbot")}</AdminTitle>
        <p className="bank-muted">{tr("Phiên bản ")}{config.version}{tr(" · Cập nhật ")}{adminDate(config.updatedAt)} · {config.updatedBy}</p>
        <label className="h-field">{tr("Mô hình")}<select aria-label={tr("Mô hình")} value={model} disabled={busy} onChange={(event) => setModel(event.target.value)}>
            {config.availableModels.map((value) => <option value={value} key={value}>{value}</option>)}
        </select></label>
        <label className="h-field">{tr("Mẫu prompt")}<textarea rows={7} value={prompt} disabled={busy} onChange={(event) => setPrompt(event.target.value)} /></label>
        <p className="bank-copy">{tr("Giữ hai biến ")}<code>{'{{user_context}}'}</code>{tr(" và ")}<code>{'{{retrieved_chunks}}'}</code>{tr(" trong mẫu prompt.")}</p>
        <div className="h-grid h-config-fields">
            <label className="h-field">{tr("Ngưỡng tin cậy")}<input type="number" min={0} max={1} step="0.01" value={confidence} disabled={busy} onChange={(event) => setConfidence(event.target.value)} /></label>
            <label className="h-field">{tr("Số đoạn truy xuất")}<input type="number" min={1} max={20} step={1} value={topK} disabled={busy} onChange={(event) => setTopK(event.target.value)} /></label>
        </div>
        {error && <AdminError error={tr(error)} retry={conflict ? reload : undefined} />}
        <button type="submit" className="bank-button bank-button--primary h-start" disabled={busy || conflict}>{busy ? tr("Đang lưu…") : tr("Lưu cấu hình")}</button>
    </form>;
}
