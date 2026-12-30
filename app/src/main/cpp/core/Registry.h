#pragma once
// Lista dos pedais disponíveis: alimenta o "+" da cadeia. Pedal novo = uma linha aqui.
#include <cstring>
#include <memory>

#include "core/Pedal.h"
#include "pedals/DelayPedal.h"
#include "pedals/HallPedal.h"
#include "pedals/IrPedal.h"
#include "pedals/ReverbPedals.h"

namespace bojo {

struct PedalDef {
    const char *type;
    std::unique_ptr<Pedal> (*create)();
};

template <typename T>
std::unique_ptr<Pedal> makePedal() { return std::make_unique<T>(); }

inline const PedalDef kPedals[] = {
    {"hall", &makePedal<HallPedal>},
    {"plate", &makePedal<PlatePedal>},
    {"room", &makePedal<RoomPedal>},
    {"cloud", &makePedal<CloudPedal>},
    {"shimmer", &makePedal<ShimmerPedal>},
    {"swell", &makePedal<SwellPedal>},
    {"ir", &makePedal<IrPedal>},
    {"delay", &makePedal<DelayPedal>},
};
inline constexpr int kPedalCount = int(sizeof(kPedals) / sizeof(kPedals[0]));

/** Cria um pedal pelo tipo; nullptr se o tipo não existe (preset de uma versão mais nova). */
inline std::unique_ptr<Pedal> createPedal(const char *type) {
    for (const auto &d : kPedals)
        if (std::strcmp(d.type, type) == 0) return d.create();
    return nullptr;
}

/** Índice do parâmetro `key` no pedal `type`, ou -1. */
inline int paramIndexOf(const char *type, const char *key) {
    auto p = createPedal(type);
    return p ? p->paramIndex(key) : -1;
}

}  // namespace bojo
