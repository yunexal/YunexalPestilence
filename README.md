# YunexalPestilence

Hardcore Medieval **Zomboid-inspired** zombie survival engine for **Paper / Purpur** (`api-version: 1.21`), featuring optional **Simple Voice Chat** acoustic noise propagation, anatomical body-health surgery, professions, squads, and seeded survival towns.

## Features
- **Acoustic Noise System**: Heavy armor movement, proximity chat, `/shout`, and `/whisper` emit calibrated noise attracting infected hordes.
- **Anatomical Health & Professions**: Interactive `/health` body anatomy & surgery GUI and `/skills` medieval profession/skill menus.
- **Squad Survival & Seeding**: Persistent SQLite survivor data, `/squad` party deployment with `/rtp`, and seeded survival towns/hamlets/road POIs.

## Commands
- `/zomboid` (`/z`, `/zb`), `/craftguide`, `/health`, `/skills`, `/squad`, `/p` (squad chat), `/shout`, `/whisper`, `/spawn`, `/rtp`

## Build
```bash
mvn clean package
```
