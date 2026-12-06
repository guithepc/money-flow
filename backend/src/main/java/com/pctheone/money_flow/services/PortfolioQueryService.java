package com.pctheone.money_flow.services;

import com.pctheone.money_flow.dto.PortfolioPositionView;

import java.util.List;

//---- Read side of the investment portfolio (PCT-117), used by the voice agent (PCT-116).
//---- Always scoped by the ownerId taken from the token, never by anything the model sends.
public interface PortfolioQueryService {

    //---- Empty when the owner has no positions.
    List<PortfolioPositionView> positions(Integer ownerId);
}
