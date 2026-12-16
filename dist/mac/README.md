# Envio Remoto de Lista M3U por Código MAC

Para enviar uma lista M3U remotamente para o aparelho de um cliente pelo **Código MAC** exibido na tela inicial do aplicativo:

1. Anote o **Código MAC** exibido no app (ex.: `4E:8A:1F:C3:90:2B`).
2. Converta para letras minúsculas sem dois-pontos: `4e8a1fc3902b`.
3. Crie um arquivo nesta pasta `dist/mac/4e8a1fc3902b.json` com o conteúdo:

```json
{
  "m3uUrl": "https://servidor-do-cliente.com/lista.m3u"
}
```

*(Também aceita `m3uText`, ou `xtreamServer` + `xtreamUser` + `xtreamPass`, e opcionalmente `brandName`.)*

4. Faça `git add dist/mac/4e8a1fc3902b.json`, `git commit` e `git push`.
5. No aparelho do cliente, ao abrir o app (ou tocar em **Buscar Lista do MAC na Nuvem**), a lista será encontrada e carregada automaticamente.
