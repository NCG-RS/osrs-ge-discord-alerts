package com.ncg.gediscordbot.model;

import java.time.LocalDateTime;

@lombok.Data
public class GePriceInfo
{
	private int buyPrice;
	private LocalDateTime buyPriceTime;
	private int sellPrice;
	private LocalDateTime sellPriceTime;
}
