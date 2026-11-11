type Recognition = {
    lang: string;
    onstart: (() => void) | null;
    onend: (() => void) | null;
    onerror: ((event: { error: string }) => void) | null;
    onresult: ((event: { results: ArrayLike<ArrayLike<{ transcript: string }>> }) => void) | null;
    start: () => void;
    stop: () => void;
    abort: () => void;
};

export function recognizeSpeech(signal: AbortSignal, onStart: () => void) {
    const browser = window as Window & {
        SpeechRecognition?: new () => Recognition;
        webkitSpeechRecognition?: new () => Recognition;
    };
    const Speech = browser.SpeechRecognition ?? browser.webkitSpeechRecognition;
    if (!Speech) throw new Error('Trình duyệt này chưa hỗ trợ nhận dạng giọng nói. Bạn có thể nhập bằng bàn phím.');
    const recognition = new Speech();
    recognition.lang = document.documentElement.lang === 'en' ? 'en-US' : 'vi-VN';
    let timer: number | undefined;
    const cancel = () => recognition.abort();
    const result = new Promise<string>((resolve, reject) => {
        let transcript = '';
        recognition.onstart = onStart;
        recognition.onresult = ({ results }) => {
            transcript = Array.from(results, (item) => item[0]?.transcript ?? '').join(' ').trim();
        };
        recognition.onerror = ({ error }) => {
            reject(new Error(error === 'not-allowed' || error === 'service-not-allowed' ? 'Hãy cho phép trình duyệt truy cập micro.'
                : error === 'no-speech' ? 'Không nhận ra lời nói. Vui lòng thử lại.'
                : 'Dịch vụ nhận dạng giọng nói của trình duyệt hiện không khả dụng.'));
        };
        recognition.onend = () => {
            if (transcript) resolve(transcript);
            else reject(new Error('Không nhận ra lời nói. Vui lòng thử lại.'));
        };
        signal.addEventListener('abort', cancel, { once: true });
        recognition.start();
        timer = window.setTimeout(() => recognition.stop(), 59_500);
    }).finally(() => {
        window.clearTimeout(timer);
        signal.removeEventListener('abort', cancel);
    });
    return { result, stop: () => recognition.stop() };
}
