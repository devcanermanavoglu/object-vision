import { useState } from 'react';
import {
  ActivityIndicator, Image, Modal, Pressable, ScrollView, StyleSheet, Text, View, useWindowDimensions,
} from 'react-native';
import { StatusBar } from 'expo-status-bar';
import * as ImagePicker from 'expo-image-picker';
import { File } from 'expo-file-system';

// Emülatörde 10.0.2.2 = geliştirme makinesi. Gerçek cihaz için EXPO_PUBLIC_API_URL verin.
const API = process.env.EXPO_PUBLIC_API_URL ?? 'http://10.0.2.2:8000';

type Detection = { objectId: string; className: string; detectionConfidence: number; x: number; y: number; w: number; h: number };
type Finding = {
  findingId: string; objectIds: string[]; title: string; assessmentStatus: 'needs_info' | 'not_assessable';
  reasons: string[]; unknowns: string[]; recommendation: string; question: string;
};
type Analysis = {
  status: 'completed' | 'not_assessable'; message: string | null; image: { width: number; height: number };
  detections: Detection[]; findings: Finding[]; modelVersion: string; verifier: string | null;
};
type Answer = 'yes' | 'no' | 'unknown';

const C = { bg: '#0B0F14', card: '#151B23', line: '#232C38', text: '#E8EDF3', dim: '#8A97A8', red: '#FF4D4F', amber: '#FFB020', green: '#2FD07A', blue: '#4C9AFF' };

export default function App() {
  const [uri, setUri] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<Analysis | null>(null);
  const [selected, setSelected] = useState<Finding | null>(null);
  const [answers, setAnswers] = useState<Record<string, Answer>>({});
  const [reported, setReported] = useState<Record<string, boolean>>({});

  async function pick(camera: boolean) {
    setError(null);
    const perm = camera ? await ImagePicker.requestCameraPermissionsAsync() : await ImagePicker.requestMediaLibraryPermissionsAsync();
    if (!perm.granted) return setError(camera ? 'Kamera izni gerekli.' : 'Galeri izni gerekli.');
    const opts: ImagePicker.ImagePickerOptions = { mediaTypes: ['images'], quality: 0.85 };
    const r = camera ? await ImagePicker.launchCameraAsync(opts) : await ImagePicker.launchImageLibraryAsync(opts);
    if (r.canceled) return;
    setUri(r.assets[0].uri);
    analyze(r.assets[0].uri);
  }

  async function analyze(u: string) {
    setBusy(true); setResult(null); setAnswers({}); setReported({}); setError(null);
    try {
      const form = new FormData();
      form.append('file', new File(u), 'room.jpg');
      const ctrl = new AbortController();
      const t = setTimeout(() => ctrl.abort(), 60000);
      const res = await fetch(`${API}/analyses`, { method: 'POST', body: form, signal: ctrl.signal });
      clearTimeout(t);
      const body = await res.json();
      if (!res.ok) throw new Error(body.detail ?? `Sunucu hatası (${res.status})`);
      setResult(body);
    } catch (e: any) {
      setError(e.name === 'AbortError' ? 'Analiz zaman aşımına uğradı.' : `Analiz başarısız: ${e.message}`);
    } finally { setBusy(false); }
  }

  const reset = () => { setUri(null); setResult(null); setError(null); };

  if (!uri) return <Home onPick={pick} error={error} />;

  return (
    <View style={s.root}>
      <StatusBar style="light" />
      <View style={s.topbar}>
        <Pressable onPress={reset} hitSlop={12}><Text style={s.link}>‹ Yeni analiz</Text></Pressable>
        <Text style={s.topTitle}>Sonuç</Text>
        <View style={{ width: 100 }} />
      </View>
      <ScrollView contentContainerStyle={{ paddingBottom: 40 }}>
        <Photo uri={uri} result={result} answers={answers} onSelect={setSelected} />
        {busy && (
          <View style={s.center}>
            <ActivityIndicator color={C.blue} size="large" />
            <Text style={s.dim}>Eşyalar taranıyor…</Text>
          </View>
        )}
        {error && (
          <View style={[s.banner, { borderColor: C.red }]}>
            <Text style={s.text}>{error}</Text>
            <Pressable style={s.btnSmall} onPress={() => analyze(uri)}><Text style={s.btnSmallText}>Tekrar dene</Text></Pressable>
          </View>
        )}
        {result && <Findings result={result} answers={answers} reported={reported} onSelect={setSelected} />}
      </ScrollView>
      <Detail
        finding={selected}
        answer={selected ? answers[selected.findingId] : undefined}
        reported={selected ? !!reported[selected.findingId] : false}
        onAnswer={(a) => selected && setAnswers({ ...answers, [selected.findingId]: a })}
        onReport={() => selected && setReported({ ...reported, [selected.findingId]: true })}
        onClose={() => setSelected(null)}
      />
    </View>
  );
}

function Home({ onPick, error }: { onPick: (camera: boolean) => void; error: string | null }) {
  return (
    <View style={[s.root, { padding: 24, justifyContent: 'center' }]}>
      <StatusBar style="light" />
      <Text style={s.kicker}>DEPREM HAZIRLIĞI</Text>
      <Text style={s.hero}>Odandaki riskli eşyaları bul</Text>
      <Text style={[s.dim, { marginTop: 10, fontSize: 15, lineHeight: 22 }]}>
        Bir oda fotoğrafı yükle. Düşebilecek veya devrilebilecek eşyaları işaretleyip ne yapman gerektiğini söyleyelim.
      </Text>
      <View style={[s.card, { marginTop: 28 }]}>
        <Text style={s.cardTitle}>İyi bir çekim için</Text>
        {['Işıkları aç, net çek', 'Eşyaların tamamı kadrajda olsun', 'Odanın köşesinden geniş açıyla çek'].map((t) => (
          <Text key={t} style={s.bullet}>•  {t}</Text>
        ))}
      </View>
      <Pressable style={s.btn} onPress={() => onPick(true)}><Text style={s.btnText}>📷  Fotoğraf çek</Text></Pressable>
      <Pressable style={[s.btn, s.btnGhost]} onPress={() => onPick(false)}><Text style={[s.btnText, { color: C.text }]}>🖼  Galeriden seç</Text></Pressable>
      {error && <Text style={[s.text, { color: C.red, marginTop: 12 }]}>{error}</Text>}
      <Text style={[s.dim, { marginTop: 24, fontSize: 12 }]}>
        Fotoğraf analiz için sunucuya gönderilir ve saklanmaz. Bu araç uzman değerlendirmesinin yerini tutmaz.
      </Text>
    </View>
  );
}

function boxColor(f: Finding, a?: Answer) {
  if (a === 'yes') return C.green;
  return f.assessmentStatus === 'not_assessable' ? C.amber : C.red;
}

function Photo({ uri, result, answers, onSelect }: {
  uri: string; result: Analysis | null; answers: Record<string, Answer>; onSelect: (f: Finding) => void;
}) {
  const { width } = useWindowDimensions();
  const ratio = result ? result.image.height / result.image.width : 0.75;
  const h = width * ratio;
  const byId = Object.fromEntries((result?.detections ?? []).map((d) => [d.objectId, d]));
  return (
    <View style={{ width, height: h, backgroundColor: '#000' }}>
      <Image source={{ uri }} style={{ width, height: h }} resizeMode="contain" />
      {result?.findings.map((f, i) => {
        const d = byId[f.objectIds[0]];
        const col = boxColor(f, answers[f.findingId]);
        return (
          <Pressable key={f.findingId} onPress={() => onSelect(f)}
            style={{ position: 'absolute', left: d.x * width, top: d.y * h, width: d.w * width, height: d.h * h, borderWidth: 2, borderColor: col, borderRadius: 4 }}>
            <View style={[s.tag, { backgroundColor: col }]}><Text style={s.tagText} numberOfLines={1}>{i + 1} ⚠</Text></View>
          </Pressable>
        );
      })}
    </View>
  );
}

function Findings({ result, answers, reported, onSelect }: {
  result: Analysis; answers: Record<string, Answer>; reported: Record<string, boolean>; onSelect: (f: Finding) => void;
}) {
  if (result.status === 'not_assessable')
    return <View style={[s.banner, { borderColor: C.amber }]}><Text style={s.cardTitle}>Değerlendirilemedi</Text><Text style={s.text}>{result.message}</Text></View>;
  if (!result.findings.length)
    return <View style={[s.banner, { borderColor: C.line }]}><Text style={s.cardTitle}>Bulgu yok</Text><Text style={s.text}>{result.message}</Text></View>;
  const open = result.findings.filter((f) => answers[f.findingId] !== 'yes').length;
  return (
    <View style={{ padding: 16 }}>
      <View style={s.summary}>
        <Text style={s.summaryNum}>{open}</Text>
        <Text style={[s.text, { flex: 1 }]}>eşya kontrol gerektiriyor. Kutulara veya listeye dokunarak ayrıntıları gör.</Text>
      </View>
      {result.findings.map((f, i) => {
        const a = answers[f.findingId];
        const col = boxColor(f, a);
        return (
          <Pressable key={f.findingId} style={s.row} onPress={() => onSelect(f)}>
            <View style={[s.num, { backgroundColor: col }]}><Text style={s.tagText}>{i + 1}</Text></View>
            <View style={{ flex: 1 }}>
              <Text style={s.rowTitle}>{f.title}{reported[f.findingId] ? '  · bildirildi' : ''}</Text>
              <Text style={s.dim} numberOfLines={1}>{f.reasons[f.reasons.length - 1]}</Text>
            </View>
            <Text style={[s.pill, { color: col, borderColor: col }]}>
              {a === 'yes' ? 'Sabit (beyan)' : f.assessmentStatus === 'not_assessable' ? 'Belirsiz' : 'Kontrol et'}
            </Text>
          </Pressable>
        );
      })}
      <Text style={[s.dim, { fontSize: 12, marginTop: 12 }]}>
        İşaretlenmeyen eşyalar güvenli kabul edilmemelidir. Model: {result.modelVersion}{result.verifier ? ` + ${result.verifier} doğrulaması` : ""}
      </Text>
    </View>
  );
}

function Detail({ finding, answer, reported, onAnswer, onReport, onClose }: {
  finding: Finding | null; answer?: Answer; reported: boolean;
  onAnswer: (a: Answer) => void; onReport: () => void; onClose: () => void;
}) {
  return (
    <Modal visible={!!finding} transparent animationType="slide" onRequestClose={onClose}>
      <Pressable style={s.scrim} onPress={onClose} />
      {finding && (
        <View style={s.sheet}>
          <View style={s.grab} />
          <Text style={s.sheetTitle}>{finding.title}</Text>
          <Section label="Neden işaretlendi">{finding.reasons.map((r) => <Text key={r} style={s.bullet}>•  {r}</Text>)}</Section>
          <Section label="Önerilen kontrol"><Text style={s.text}>{finding.recommendation}</Text></Section>
          <Section label="Görüntüden bilinemeyenler"><Text style={s.dim}>{finding.unknowns.join(' · ')}</Text></Section>
          <Section label={finding.question}>
            <View style={{ flexDirection: 'row', gap: 8 }}>
              {([['yes', 'Evet'], ['no', 'Hayır'], ['unknown', 'Bilmiyorum']] as const).map(([k, l]) => (
                <Pressable key={k} onPress={() => onAnswer(k)} style={[s.choice, answer === k && { borderColor: C.blue, backgroundColor: '#1B2A40' }]}>
                  <Text style={s.text}>{l}</Text>
                </Pressable>
              ))}
            </View>
            {answer === 'yes' && <Text style={[s.dim, { marginTop: 8 }]}>Beyanın kaydedildi. Bağlantının yeterliliği doğrulanmadı; düzenli kontrol et.</Text>}
            {answer === 'no' && <Text style={[s.text, { marginTop: 8, color: C.red }]}>Öncelikli: {finding.recommendation}</Text>}
          </Section>
          <Pressable onPress={onReport} disabled={reported} style={{ marginTop: 16 }}>
            <Text style={[s.link, reported && { color: C.dim }]}>{reported ? 'Teşekkürler, bildirildi' : 'Yanlış tespit mi? Bildir'}</Text>
          </Pressable>
        </View>
      )}
    </Modal>
  );
}

const Section = ({ label, children }: { label: string; children: React.ReactNode }) => (
  <View style={{ marginTop: 16 }}><Text style={s.label}>{label}</Text>{children}</View>
);

const s = StyleSheet.create({
  root: { flex: 1, backgroundColor: C.bg },
  topbar: { paddingTop: 52, paddingHorizontal: 16, paddingBottom: 12, flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center' },
  topTitle: { color: C.text, fontSize: 17, fontWeight: '700' },
  link: { color: C.blue, fontSize: 15, fontWeight: '600' },
  kicker: { color: C.red, fontWeight: '800', letterSpacing: 2, fontSize: 12 },
  hero: { color: C.text, fontSize: 34, fontWeight: '800', marginTop: 8, lineHeight: 40 },
  text: { color: C.text, fontSize: 15, lineHeight: 21 },
  dim: { color: C.dim, fontSize: 13, lineHeight: 19 },
  card: { backgroundColor: C.card, borderRadius: 16, padding: 16, borderWidth: 1, borderColor: C.line },
  cardTitle: { color: C.text, fontWeight: '700', fontSize: 15, marginBottom: 6 },
  bullet: { color: C.text, fontSize: 14, lineHeight: 22 },
  btn: { backgroundColor: C.red, borderRadius: 14, paddingVertical: 16, alignItems: 'center', marginTop: 14 },
  btnGhost: { backgroundColor: 'transparent', borderWidth: 1, borderColor: C.line },
  btnText: { color: '#fff', fontSize: 16, fontWeight: '700' },
  btnSmall: { marginTop: 10, alignSelf: 'flex-start', backgroundColor: C.blue, borderRadius: 10, paddingHorizontal: 14, paddingVertical: 8 },
  btnSmallText: { color: '#fff', fontWeight: '700' },
  center: { alignItems: 'center', padding: 32, gap: 12 },
  banner: { margin: 16, padding: 16, borderRadius: 14, borderWidth: 1, backgroundColor: C.card },
  tag: { position: 'absolute', top: -2, left: -2, minWidth: 34, paddingHorizontal: 5, borderBottomRightRadius: 6 },
  tagText: { color: '#fff', fontWeight: '800', fontSize: 11 },
  summary: { flexDirection: 'row', alignItems: 'center', gap: 14, backgroundColor: C.card, borderRadius: 16, padding: 16, marginBottom: 12, borderWidth: 1, borderColor: C.line },
  summaryNum: { color: C.red, fontSize: 40, fontWeight: '800' },
  row: { flexDirection: 'row', alignItems: 'center', gap: 12, paddingVertical: 12, borderBottomWidth: 1, borderBottomColor: C.line },
  num: { width: 28, height: 28, borderRadius: 14, alignItems: 'center', justifyContent: 'center' },
  rowTitle: { color: C.text, fontSize: 15, fontWeight: '600' },
  pill: { borderWidth: 1, borderRadius: 999, paddingHorizontal: 10, paddingVertical: 3, fontSize: 12, fontWeight: '700', overflow: 'hidden' },
  scrim: { flex: 1, backgroundColor: 'rgba(0,0,0,0.55)' },
  sheet: { backgroundColor: C.card, borderTopLeftRadius: 24, borderTopRightRadius: 24, padding: 20, paddingBottom: 36 },
  grab: { width: 40, height: 4, borderRadius: 2, backgroundColor: C.line, alignSelf: 'center', marginBottom: 12 },
  sheetTitle: { color: C.text, fontSize: 22, fontWeight: '800' },
  label: { color: C.dim, fontSize: 12, fontWeight: '700', textTransform: 'uppercase', letterSpacing: 1, marginBottom: 6 },
  choice: { flex: 1, borderWidth: 1, borderColor: C.line, borderRadius: 12, paddingVertical: 10, alignItems: 'center' },
});
