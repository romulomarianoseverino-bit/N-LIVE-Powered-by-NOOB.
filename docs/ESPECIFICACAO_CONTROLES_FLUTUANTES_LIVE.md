# Especificação visual — controles da transmissão N LIVE

## Referências obrigatórias

- **Estilo e formato dos botões:** https://raw.githubusercontent.com/romulomarianoseverino-bit/N-LIVE-Powered-by-NOOB./refs/heads/main/Imagens/Screenshot_20261204_143710_N%20Live.jpg
- **Tamanho da bolha flutuante:** https://github.com/romulomarianoseverino-bit/N-LIVE-Powered-by-NOOB./blob/main/Imagens/Screenshot_20261204_144411_One%20UI%20Home.jpg

## Requisitos pedidos

1. Reproduzir o estilo, formato, proporções, acabamento e organização dos botões conforme a primeira imagem. Não substituir por um design genérico ou inventar outra disposição.
2. Dimensionar a bolha flutuante conforme a segunda imagem. A imagem é a referência visual de tamanho; não usar uma barra preta grande no lugar da bolha.
3. Exibir o contador de pessoas assistindo simultaneamente à transmissão, usando o número real fornecido pela fonte da transmissão. Não inventar, estimar nem simular espectadores. Quando o dado estiver indisponível, mostrar estado indisponível em vez de zero fictício.
4. Exibir o chat da transmissão conforme a referência enviada, com mensagens reais do chat ao vivo. Não apresentar mensagens de exemplo como se fossem mensagens recebidas.
5. Manter a identidade visual do N LIVE. As referências determinam a aparência e a escala; não copiar marca, nome ou identidade de outro aplicativo.
6. Preservar a acessibilidade dos controles, a possibilidade de abrir o chat e as ações existentes de transmissão. O botão de encerrar deve continuar claramente identificável e exigir a confirmação já prevista pelo fluxo do aplicativo, se houver.
7. A bolha, o contador e o chat devem permanecer compactos e não bloquear desnecessariamente o conteúdo da tela. A posição e o comportamento de arraste devem respeitar os limites visíveis da tela.
8. Não considerar a tarefa concluída apenas porque os componentes visuais foram criados. Verificar integração com a tela real de transmissão, origem dos dados do contador/chat, compilação e comportamento no dispositivo.
9. Não alterar a branch main diretamente. Trabalhar em branch de desenvolvimento e relatar separadamente o que foi implementado, compilado e testado.

## Critério de aceite

A implementação só pode ser declarada concluída depois de comparar o resultado com as duas imagens de referência e confirmar que os botões, a bolha, o contador simultâneo e o chat correspondem ao pedido e funcionam durante uma transmissão real.
