package com.senabar.pos.data.local

import com.senabar.pos.data.local.entity.RoomEntity
import com.senabar.pos.data.local.entity.RoomStatus

/**
 * Default facility room inventory seeded independently of Bar & Kitchen catalog items.
 */
object RoomCatalogSeed {

  val ROOM_TYPES = listOf(
    "Standard Single",
    "Standard Double",
    "Deluxe Twin",
    "Deluxe Queen",
    "Executive Suite",
    "VIP Cottage"
  )

  fun defaultRooms(nowMillis: Long = System.currentTimeMillis()): List<RoomEntity> = listOf(
    RoomEntity(
      roomId = "room-101",
      roomNumber = "101",
      roomName = "Acacia Standard Single",
      briefDescription = "Cozy single room with ensuite hot shower, Wi-Fi, and work desk.",
      roomType = "Standard Single",
      maxOccupants = 1,
      pricePerNightKes = 3500.0,
      status = RoomStatus.AVAILABLE,
      isActive = true,
      createdAt = nowMillis,
      updatedAt = nowMillis
    ),
    RoomEntity(
      roomId = "room-102",
      roomNumber = "102",
      roomName = "Savanna Standard Single",
      briefDescription = "Quiet ground-floor single room with smart TV, Wi-Fi, and tea tray.",
      roomType = "Standard Single",
      maxOccupants = 1,
      pricePerNightKes = 3500.0,
      status = RoomStatus.AVAILABLE,
      isActive = true,
      createdAt = nowMillis,
      updatedAt = nowMillis
    ),
    RoomEntity(
      roomId = "room-103",
      roomNumber = "103",
      roomName = "Baobab Standard Double",
      briefDescription = "Comfortable queen-bed double room overlooking the courtyard garden.",
      roomType = "Standard Double",
      maxOccupants = 2,
      pricePerNightKes = 5000.0,
      status = RoomStatus.AVAILABLE,
      isActive = true,
      createdAt = nowMillis,
      updatedAt = nowMillis
    ),
    RoomEntity(
      roomId = "room-104",
      roomNumber = "104",
      roomName = "Mara Standard Double",
      briefDescription = "Bright double room with balcony seating, rain shower, and fast Wi-Fi.",
      roomType = "Standard Double",
      maxOccupants = 2,
      pricePerNightKes = 5200.0,
      status = RoomStatus.AVAILABLE,
      isActive = true,
      createdAt = nowMillis,
      updatedAt = nowMillis
    ),
    RoomEntity(
      roomId = "room-201",
      roomNumber = "201",
      roomName = "Rift Valley Deluxe Twin",
      briefDescription = "Spacious twin-bed room ideal for colleagues or travelers, with mini-fridge.",
      roomType = "Deluxe Twin",
      maxOccupants = 2,
      pricePerNightKes = 6800.0,
      status = RoomStatus.AVAILABLE,
      isActive = true,
      createdAt = nowMillis,
      updatedAt = nowMillis
    ),
    RoomEntity(
      roomId = "room-202",
      roomNumber = "202",
      roomName = "Naivasha Deluxe Queen",
      briefDescription = "Upper-floor deluxe queen room with lounge chair, AC, and garden balcony.",
      roomType = "Deluxe Queen",
      maxOccupants = 2,
      pricePerNightKes = 7500.0,
      status = RoomStatus.AVAILABLE,
      isActive = true,
      createdAt = nowMillis,
      updatedAt = nowMillis
    ),
    RoomEntity(
      roomId = "room-203",
      roomNumber = "203",
      roomName = "Amboseli Deluxe Queen",
      briefDescription = "Corner deluxe queen room with plush bedding, AC, and sunset terrace view.",
      roomType = "Deluxe Queen",
      maxOccupants = 2,
      pricePerNightKes = 7800.0,
      status = RoomStatus.AVAILABLE,
      isActive = true,
      createdAt = nowMillis,
      updatedAt = nowMillis
    ),
    RoomEntity(
      roomId = "room-301",
      roomNumber = "301",
      roomName = "Kilimanjaro Executive Suite",
      briefDescription = "King suite with separate sitting lounge, dining nook, AC, and private bar.",
      roomType = "Executive Suite",
      maxOccupants = 3,
      pricePerNightKes = 11500.0,
      status = RoomStatus.AVAILABLE,
      isActive = true,
      createdAt = nowMillis,
      updatedAt = nowMillis
    ),
    RoomEntity(
      roomId = "room-302",
      roomNumber = "302",
      roomName = "Victoria Executive Suite",
      briefDescription = "Executive king suite featuring soaking tub, balcony lounge, and room service.",
      roomType = "Executive Suite",
      maxOccupants = 3,
      pricePerNightKes = 12500.0,
      status = RoomStatus.AVAILABLE,
      isActive = true,
      createdAt = nowMillis,
      updatedAt = nowMillis
    ),
    RoomEntity(
      roomId = "room-401",
      roomNumber = "401",
      roomName = "Sena VIP Garden Cottage",
      briefDescription = "Private luxury cottage with king bedroom, patio lounge, AC, and priority service.",
      roomType = "VIP Cottage",
      maxOccupants = 4,
      pricePerNightKes = 18000.0,
      status = RoomStatus.AVAILABLE,
      isActive = true,
      createdAt = nowMillis,
      updatedAt = nowMillis
    )
  )
}
