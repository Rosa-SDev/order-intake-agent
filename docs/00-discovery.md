# Discovery: Order Intake for a Small Cookie Business

> Status: draft · Author: Rosa Isabel Peña Yagüe
>
> Purpose: understand the current ordering process **before** choosing any technology.
> The request "we need an AI agent for orders" is treated as a hypothesis, not a spec.

<!--
GUÍA PARA ROSA (borra estos comentarios al terminar):
- Escríbelo en inglés, con frases cortas y concretas. Es evidencia de tu inglés escrito.
- Describe cómo funcionaba DE VERDAD tu negocio, no cómo "debería" funcionar.
- Donde no recuerdes un dato exacto, usa un rango razonable y márcalo como "estimate".
- Todo ejemplo de mensaje debe ser inventado (sin nombres ni teléfonos reales).
-->

## 1. Context

<!-- ¿Qué vendías, a quién, dónde, con qué frecuencia? ¿Quién atendía los pedidos? -->

- Business: small homemade cookie business selling to university students and staff.
- Channels: Instagram profile with a WhatsApp link for orders.
- Order volume: _<estimate: N orders per week>_
- Who handles orders: _<the owner, alone?>_

## 2. Current process (as-is)

<!-- Paso a paso, desde que llega el mensaje hasta que se entrega la galleta. -->

1. Customer sends a free-text message on WhatsApp/Instagram.
2. _<Owner reads it and ...>_
3. _<...>_
4. _<Delivery / payment>_

### Example messages (synthetic)

<!-- Escribe 8–10 mensajes realistas e inventados, incluyendo los difíciles. -->

| # | Message | What the owner had to figure out |
|---|---------|----------------------------------|
| 1 | "hola me apartas 3 de chips y 2 red velvet pa mañana a las 10 en el bloque 5?" | products, quantities, date, time, place |
| 2 | _<ambiguous message>_ | |
| 3 | _<message with a product that does not exist>_ | |

## 3. Decision points

<!-- ¿Qué decidías tú en cada pedido? Ej.: ¿hay stock?, ¿alcanzo a hornear?, ¿entrego en ese lugar? -->

| Decision | Inputs needed | Rule today |
|----------|---------------|------------|
| Is there enough stock? | catalog, current stock | _<...>_ |
| Can it be delivered at that time/place? | | |
| What is the total price? | price list, quantities | _<...>_ |

## 4. Exceptions and edge cases

<!-- Lo que se salía de lo normal: cambios de pedido, cancelaciones, productos agotados,
     mensajes sin fecha, pagos por transferencia, etc. -->

- _<...>_

## 5. Pain points

<!-- ¿Qué te quitaba tiempo o causaba errores? Sé concreta. -->

- _<e.g. re-reading long chats to find what was ordered>_
- _<e.g. forgetting to write an order down>_

## 6. Which parts actually need AI?

<!-- Para cada paso del proceso: ¿se resuelve eliminándolo, con software normal, o con un LLM?
     Esta tabla es el corazón del proyecto: justifica dónde SÍ y dónde NO usar IA. -->

| Step | Intervention | Why |
|------|--------------|-----|
| Understand a free-text message | LLM (structured output) | Natural language varies too much for fixed rules |
| Check stock | Traditional code | Deterministic; must be exact |
| Compute price | Traditional code | Deterministic; must be exact |
| Confirm the order | Human | Business commitment; errors are costly |
| _<...>_ | | |

## 7. Success metrics

<!-- ¿Cómo sabrías que el sistema funciona? -->

- Extraction accuracy on the evaluation set: target _<e.g. ≥ 90%>_ of messages parsed with correct products and quantities.
- Zero orders confirmed without human approval.
- Time to register an order: from _<current estimate>_ to _<target>_.

## 8. Out of scope

- Direct WhatsApp/Instagram integration (messages are submitted through an API).
- Payments.
- Real customer data.

## 9. Open questions

- _<...>_
