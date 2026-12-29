# SuperBeatMaker

App Android para criar instrumentais (beats) a arrastar samples para uma timeline, ao estilo dos antigos programas eJay. Também pesquisa e transfere músicas e vídeos para lhes recortares trechos.

| Timeline a tocar | Blocos com pegas | Pesquisa e escuta | Corte do trecho |
|---|---|---|---|
| <img src="docs/prints/estudio.png" width="200" alt="Timeline a tocar"> | <img src="docs/prints/blocos.png" width="200" alt="Blocos com pegas"> | <img src="docs/prints/escuta.png" width="200" alt="Pesquisa e escuta"> | <img src="docs/prints/corte.png" width="200" alt="Corte do trecho"> |

![Vista horizontal](docs/prints/horizontal.png)

## Instalar

Descarrega o APK na página de [Releases](https://github.com/tiagoventura7/SuperBeatMaker/releases) e abre-o no telemóvel. Precisa de Android 8 ou superior.

- `arm64-v8a`: praticamente todos os telemóveis atuais
- `armeabi-v7a`: telemóveis antigos de 32 bits
- `x86_64`: emuladores e alguns Chromebooks

## O que faz

- **90 sons incluídos**, em 10 categorias: bateria, percussão, batidas soltas, baixo, teclas, sintetizador, guitarra, pads, voz e efeitos. São todos sintetizados pela própria app ao tempo e tom do projeto, por isso encaixam sempre e não têm direitos de terceiros.
- **Timeline de 12 pistas** com arrastar, mover, repetir, dividir e duplicar blocos, volume por bloco e por pista, balanço, mudo, solo, zoom e anular/refazer.
- **Pegas nos dois lados** de cada bloco, para o encurtar ou prolongar pelo início ou pelo fim.
- **Tom e duração (pitch e stretch)** de cada bloco, independentes um do outro: ±12 meios-tons com afinação fina, e de metade ao dobro da duração.
- **Cursor arrastável** para qualquer posição, com botões para ir ao início e ao fim.
- **Seleção de tempo**: mantém premido e arrasta para repetir, duplicar ou apagar essa parte em todas as pistas.
- **Pesquisa** no YouTube, SoundCloud, Openverse (Freesound, Jamendo, Wikimedia) e Internet Archive, mais links de centenas de outros sites e ficheiros do telemóvel.
- **Ouvir antes de transferir**: toca num resultado para o ouvir, com a waveform da música e um cursor para saltar a qualquer ponto.
- **Gravação de voz** pelo microfone, com contagem e, se quiseres, por cima da mix. A gravação fica alinhada com a música e guardada em Os meus.
- **Corte de trechos** com forma de onda, deteção de BPM e ajuste automático ao tempo do projeto sem mudar o tom.
- **Exportação** em M4A ou WAV e projetos guardados no telemóvel.
- **Atualizações dentro da app**: o botão Acerca pisca a vermelho quando há uma versão nova e instala-a.
- Em português, e em inglês nos telemóveis noutros idiomas.

## Limitações desta versão

- A escuta do **YouTube** foi confirmada num telemóvel. As transferências ainda não, porque o YouTube recusa os servidores onde a app é testada. SoundCloud, Openverse, Internet Archive e links diretos foram testados com sucesso.
- Conteúdos com proteção DRM, privados ou em direto não podem ser transferidos.
- De cada música são usados, no máximo, os primeiros 20 minutos, e cada trecho pode ter até 90 segundos.
- Dos vídeos aproveita-se o som; a imagem não é usada.

## Autoria

Criado por Cloé Ventura.

## Direitos de autor

Usa apenas conteúdos que tens direito a usar. As condições do YouTube e de outros serviços restringem as transferências, e publicar uma música com trechos de outra pode exigir autorização. O Openverse mostra a licença de cada som.

## Compilar

`./gradlew assembleRelease`, com o SDK Android 36 e Java 17. Cada envio para `main` é compilado e testado num emulador pelo GitHub Actions; mudar a `versionName` em `main` publica uma pre-release.

Os APK são assinados com uma chave de testes incluída no repositório, para poderem ser atualizados uns por cima dos outros. Instala-os só a partir daqui. Para uma loja é preciso uma chave privada.

## Licença

GPL-3.0 (ver [LICENSE](LICENSE)), exigida pela biblioteca [youtubedl-android](https://github.com/yausername/youtubedl-android), que inclui o [yt-dlp](https://github.com/yt-dlp/yt-dlp).
