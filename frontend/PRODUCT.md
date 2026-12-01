# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

O PACTO é um projeto educacional e de portfólio. Na interface, dois participantes de demonstração alternam a identidade ativa para propor desafios, responder a propostas, confirmar resultados e consultar suas carteiras. O público prioritário entre quem avalia o portfólio, quem estuda engenharia de software e quem usa a demonstração permanece em aberto.

## Product Purpose

O PACTO demonstra como um sistema mantém operações consistentes sob concorrência, falhas e novas tentativas. A demonstração é bem-sucedida quando é possível acompanhar um desafio de ponta a ponta, entender seu efeito sobre os créditos e verificar que repetir um comando não duplica seus efeitos.

## Positioning

O ciclo de um desafio é uma demonstração verificável de custódia e integridade transacional. A API registra respostas idempotentes no PostgreSQL e aplica os efeitos de negócio na mesma transação. O saldo e o extrato permitem acompanhar o resultado dessas operações.

## Operating Context

A aplicação web oferece consulta de carteira e extrato em `/wallet` e gerenciamento de desafios em `/challenges`. A demonstração usa identidades selecionáveis e uma API real. As instruções locais estão no [README](../README.md).

## Capabilities and Constraints

- Cada participante de demonstração começa com 100 créditos fictícios, sem valor monetário.
- Criar um desafio não movimenta créditos. Apenas o convidado pode aceitá-lo e apenas o criador pode cancelá-lo enquanto estiver aberto.
- O aceite verifica o saldo dos dois participantes e reserva as duas contribuições de forma atômica. Cada participante confirma o resultado uma vez. Confirmações concordantes liquidam o desafio. Resultados divergentes mantêm os créditos em custódia.
- O MVP usa identificação de demonstração e não oferece autenticação real nem resolução administrativa de disputas.
- Após um resultado incerto, a aba pode recuperar o comando com a chave e o payload originais. Uma nova consulta mostra o estado atual do desafio.

## Brand Commitments

O produto se chama PACTO. A interface e a documentação do produto usam português do Brasil. A comunicação apresenta créditos como unidades fictícias e usa os termos desafio, reserva, custódia, liquidação e disputa nos respectivos estágios.

## Evidence on Hand

O [README](../README.md) e a [documentação técnica](../docs/) registram o fluxo, os contratos e as garantias. A suíte do backend exercita idempotência, concorrência e integridade contábil com PostgreSQL. Os testes do frontend cobrem recuperação de comandos e o cliente HTTP.

## Product Principles

- Mostrar o estado confirmado pelo servidor e o efeito correspondente na carteira.
- Preservar o contexto e os dados de uma operação durante a recuperação.
- Comunicar o que foi confirmado, o que permanece incerto e quando o usuário pode agir.
- Permitir que as duas perspectivas do desafio sejam percorridas com as identidades de demonstração.
