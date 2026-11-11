import { useText } from '../accountState';
import { useEffect, useRef, useState } from 'react';
import { USE_MOCK } from '../api';
import { recognizeSpeech } from '../browserSpeech';
import { transcribeChat } from '../chatApi';
import { useChat } from '../chatState';
import { BankIcon } from './bankingUi';

export function ChatVoiceButton({ disabled, onBusyChange }: { disabled: boolean; onBusyChange: (busy: boolean) => void }) {
    const tr = useText();
    const { setDraft } = useChat();
    const [stage, setStage] = useState<'idle' | 'requesting' | 'recording' | 'processing'>('idle');
    const [error, setError] = useState('');
    const resource = useRef<{ recorder: MediaRecorder; stream: MediaStream; timeout: number } | null>(null);
    const speech = useRef<ReturnType<typeof recognizeSpeech> | null>(null);
    const lifetime = useRef<AbortController | null>(null);

    useEffect(() => {
        const abort = new AbortController();
        lifetime.current = abort;
        return () => {
            abort.abort();
            const active = resource.current;
            if (active) {
                window.clearTimeout(active.timeout);
                if (active.recorder.state !== 'inactive') active.recorder.stop();
                active.stream.getTracks().forEach((track) => track.stop());
                resource.current = null;
            }
        };
    }, []);

    async function record() {
        setError('');
        if (stage === 'recording') {
            if (speech.current) {
                speech.current.stop();
                setStage('processing');
            } else resource.current?.recorder.stop();
            return;
        }
        const signal = lifetime.current?.signal;
        if (!signal) return;
        if (USE_MOCK) {
            setStage('requesting');
            onBusyChange(true);
            try {
                speech.current = recognizeSpeech(signal, () => setStage('recording'));
                const text = await speech.current.result;
                if (!signal.aborted) setDraft(text, 'voice');
            } catch (e) {
                if (!signal.aborted) setError((e as Error).message);
            } finally {
                speech.current = null;
                if (!signal.aborted) { setStage('idle'); onBusyChange(false); }
            }
            return;
        }
        if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === 'undefined') {
            setError('Trình duyệt hiện không hỗ trợ ghi âm.');
            return;
        }
        const mimeType = ['audio/webm;codecs=opus', 'audio/webm', 'audio/ogg;codecs=opus'].find((type) => MediaRecorder.isTypeSupported(type));
        if (!mimeType) { setError('Trình duyệt không hỗ trợ định dạng ghi âm WebM hoặc Ogg.'); return; }
        let stream: MediaStream | undefined;
        setStage('requesting');
        onBusyChange(true);
        try {
            stream = await navigator.mediaDevices.getUserMedia({ audio: true });
            if (signal.aborted) { stream.getTracks().forEach((track) => track.stop()); return; }
            const recorder = new MediaRecorder(stream, { mimeType, audioBitsPerSecond: 64_000 });
            const chunks: Blob[] = [];
            recorder.ondataavailable = (event) => { if (event.data.size) chunks.push(event.data); };
            recorder.onerror = () => {
                if (!signal.aborted) setError('Không ghi âm được. Vui lòng thử lại.');
            };
            recorder.onstop = async () => {
                if (resource.current?.recorder === recorder) {
                    window.clearTimeout(resource.current.timeout);
                    resource.current = null;
                }
                stream?.getTracks().forEach((track) => track.stop());
                if (signal.aborted) return;
                setStage('processing');
                try {
                    const blob = new Blob(chunks, { type: recorder.mimeType });
                    if (!blob.size || blob.size > 5_000_000) throw new Error('Bản ghi phải có âm thanh và nhỏ hơn 5 MB.');
                    const result = await transcribeChat(blob, signal);
                    if (!result.text?.trim()) throw new Error('Không nhận ra lời nói. Vui lòng thử lại.');
                    if (!signal.aborted) setDraft(result.text, 'voice');
                } catch (e) {
                    if (!signal.aborted) setError((e as Error).message || 'Không nhận ra lời nói.');
                } finally {
                    if (!signal.aborted) { setStage('idle'); onBusyChange(false); }
                }
            };
            recorder.start();
            resource.current = { recorder, stream, timeout: window.setTimeout(() => {
                if (recorder.state !== 'inactive') recorder.stop();
            }, 59_500) };
            setStage('recording');
        } catch (e) {
            stream?.getTracks().forEach((track) => track.stop());
            if (!signal.aborted) {
                setStage('idle');
                onBusyChange(false);
                setError((e as Error).name === 'NotAllowedError' ? 'Hãy cho phép truy cập micro để ghi âm.' : 'Không mở được micro.');
            }
        }
    }

    return <>
        <button type="button" className="bank-icon-button d-voice" onClick={() => void record()} aria-label={stage === 'recording' ? tr("Dừng ghi âm") : tr("Nhập bằng giọng nói")}
            title={USE_MOCK ? tr("Nhận dạng giọng nói bằng dịch vụ của trình duyệt") : undefined}
            aria-pressed={stage === 'recording'} disabled={disabled || stage === 'requesting' || stage === 'processing'}>
            {stage === 'recording' ? <span className="d-record-dot" /> : <BankIcon name="dMic" />}
        </button>
        {stage !== 'idle' && <span className="d-voice-status" role="status">{stage === 'recording' ? tr("Đang ghi âm…") : stage === 'processing' ? tr("Đang nhận dạng…") : tr("Đang mở micro…")}</span>}
        {error && <p className="d-voice-status bank-error" role="alert">{tr(error)}</p>}
    </>;
}
