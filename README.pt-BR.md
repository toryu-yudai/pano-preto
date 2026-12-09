# Pano Preto

**Removedor universal de anúncios para Android — tela preta + mudo enquanto o anúncio toca, fecha sozinho quando dá para pular. Sem root.**

Os apps mostram anúncio toda vez que você abre: app open na abertura, intersticial entre fases ou telas, vídeo premiado. O Pano Preto deixa tudo invisível: quando um anúncio abre em qualquer app, a tela fica preta, o áudio é mutado e o anúncio é fechado sozinho assim que dá para pular. O anúncio continua tocando por baixo — então o vídeo premiado ainda libera a recompensa — você só não vê nem ouve.

## Como funciona

1. **Detecta** — o anúncio é desenhado pelo SDK de ads (AdMob, Unity Ads, AppLovin, ironSource), não pelo app, então os sinais são os mesmos em qualquer app: a janela em primeiro plano vira uma Activity do SDK, aparece um contador, ou aparece o selo "Anúncios".
2. **Esconde** — uma tela preta cobre o anúncio e o áudio é mutado.
3. **Fecha** — uma única cadeia, sem bifurcação: acha o botão de fechar/pular por texto ou descrição (com filtro de canto, para nunca confundir com o botão "Baixe" lá embaixo), tenta `ACTION_CLICK` no nó, depois no pai, depois um toque por gesto nas coordenadas dele, e por fim um toque no canto superior direito depois que o contador zera. Isso cobre botão só com ícone (como o ">>" amarelo do Litmatch) e botão com texto.
4. **Vídeo premiado espera** — o anúncio premiado nunca é fechado antes da hora. A tela preta fica até o fim e o botão de coletar aparecer.

## Ensinar uma vez por app

Se um botão de fechar não for reconhecido, toque em **Ensinar** ao lado do app na lista, abra o app e toque no botão de fechar quando o anúncio aparecer. O Pano Preto salva a assinatura daquele botão (id, texto, descrição, classe, posição) para aquele app e fecha sozinho da próxima vez.

## Instalar

1. Baixe o APK de debug na aba [Actions](../../actions) (artefato `pano-preto-debug`) ou em [Releases](../../releases), quando disponível.
2. Instale o APK (permita instalar de fontes desconhecidas para o navegador/app de arquivos).
3. Abra o Pano Preto e libere duas permissões:
   - **Serviço de acessibilidade** — é assim que o app lê a tela para achar o botão de fechar do anúncio. Ele não lê senhas nem o conteúdo dos seus apps, só os controles do anúncio.
   - **Desenhar sobre outros apps** — é assim que a tela preta aparece por cima do anúncio.
4. Escolha quais apps monitorar (por padrão, todos os apps instalados são monitorados).

## Status

v1 MVP. Funciona no Android 8.0+ (API 26). Ainda não testado num celular de verdade — é um build inicial; reporte o que funciona e o que não funciona em [Issues](../../issues).

**Não está na v1:** bloqueio por DNS/VPN, bloqueio de banner, regras compartilhadas da comunidade, distribuição na Play Store.

## Compilar

```bash
./gradlew assembleDebug
```

O APK fica em `app/build/outputs/apk/debug/app-debug.apk`. O CI compila a cada push na `main`.

## Permissões

| Permissão | Para quê |
|---|---|
| Serviço de acessibilidade (`BIND_ACCESSIBILITY_SERVICE`) | Ler a tela para detectar anúncios e tocar no botão de fechar/pular. |
| Desenhar sobre outros apps (`SYSTEM_ALERT_WINDOW`) | Mostrar a tela preta enquanto o anúncio toca. |
| Serviço em primeiro plano (`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`) | Manter o app vivo com uma notificação persistente. |

Sem conta, sem servidor, nenhum dado sai do aparelho. Regras e estatísticas ficam salvas no aparelho.

## Licença

MIT — veja [LICENSE](LICENSE).
