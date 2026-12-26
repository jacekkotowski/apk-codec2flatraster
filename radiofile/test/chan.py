"""The sound's way from phone to phone, on a computer. python3 chan.py IN OUT SEED SNR PATH...   8 kHz, 16 bit, mono, raw.
SNR in dB in 3 kHz, for FreeDV's DATAC1 at the same peak level (a transmitter's limit is its peak); 99: no noise.
PATH, in order: room D (phone loudspeaker to microphone, sound against echo D dB) | fm (a handheld's limiter, and the 300 to 3000 Hz filters of both
radios) | fade (shortwave: two paths 2 ms apart, each fading at about 1 Hz) | off HZ (mistuned SSB) | ppm N (clock difference) | drop SECONDS (a gap)"""
import sys, numpy as np
a = sys.argv; x = np.fromfile(a[1], '<i2').astype(float); rng = np.random.default_rng(int(a[3])); snr = float(a[4]); i = 5
def filt(x, H):
    n = len(x) + 4000; return np.fft.irfft(np.fft.rfft(x, n) * H(1j * np.fft.rfftfreq(n, 1 / 8000.0)), n)[:len(x)]
def analytic(x):
    X = np.fft.fft(x); X[len(X) // 2:] = 0; return np.fft.ifft(2 * X)
def rms(x): return np.sqrt(np.mean(x[np.abs(x) > 50] ** 2))
def low(s): return 1 / ((s + 1) * (s * s + s + 1))
def high(s): return s ** 3 / ((s + 1) * (s * s + s + 1))
def ray(n):
    m = n // 800 + 4; r = rng.standard_normal(m) + 1j * rng.standard_normal(m); w = np.hanning(9); r = np.convolve(r, w / np.sqrt((w ** 2).sum()), 'same'); t = np.arange(n) / 800.0
    return np.interp(t, np.arange(m), r.real) + 1j * np.interp(t, np.arange(m), r.imag)
while i < len(a):
    k = a[i]; i += 1; v = None if k in ('fm', 'fade') else float(a[i]); i += v is not None; p = rms(x)
    if k == 'room':
        x = filt(x, lambda s: (s / 400) ** 2 / (1 + 1.4 * s / 400 + (s / 400) ** 2) / (1 + (abs(s) / 3400) ** 8))
        m = 3200; h = rng.standard_normal(m) * 10 ** (-3 * np.arange(m) / 8000 / 0.3); h[:16] = 0; h *= 10 ** (-v / 20) / np.sqrt((h ** 2).sum()); h[0] = 1
        n = len(x) + m; x = np.fft.irfft(np.fft.rfft(x, n) * np.fft.rfft(h, n), n)[:len(x)]
    elif k == 'fm':
        x = np.tanh(x / 16384 * 1.2) * 16384 / np.tanh(1.2); x = filt(x, lambda s: (low(s / 3000) * high(s / 300)) ** 2)
    elif k == 'fade': z = analytic(x); x = np.real(z * ray(len(x)) + np.concatenate([np.zeros(16), z[:-16]]) * ray(len(x))) / 2
    elif k == 'off': x = np.real(analytic(x) * np.exp(2j * np.pi * v * np.arange(len(x)) / 8000))
    elif k == 'ppm': x = np.interp(np.arange(0, len(x) - 1, 1 + v * 1e-6), np.arange(len(x)), x)
    elif k == 'drop': n = int(v * 8000); s = len(x) // 3; x[s:s + n] = 0
    if k in ('room', 'fm'): x *= p / rms(x)
if snr < 99: x = x + rng.standard_normal(len(x)) * np.sqrt(7201.0 ** 2 / 10 ** (snr / 10) * 4000 / 3000)
np.round(x * min(1, 30000 / np.abs(x).max())).astype('<i2').tofile(a[2])
