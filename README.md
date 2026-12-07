# EcoCampusAlert
### Smart Campus Resource and Energy Optimization System

EcoCampusAlert is a smart campus-oriented project designed to bring together campus resource management, energy optimization, and alert-related functionality through a mobile application and Java backend.

## Project Overview

The project combines a mobile frontend built with Expo and React Native technologies with a Java-based backend module using Maven.

The goal is to explore smarter campus operations through software-based resource management and energy optimization.

## Architecture

```text
EcoCampusAlert
│
├── EcoCampusAlert/       # Mobile frontend
│   ├── App.js
│   ├── alert-bridge.js
│   ├── assets/
│   └── package.json
│
└── optimizer/            # Java backend
    ├── src/
    │   └── main/java/
    │       └── com/campus/
    └── pom.xml
```

## Tech Stack

### Frontend
- JavaScript
- React Native
- Expo

### Backend
- Java
- Maven

### Concepts and Components
- Observer pattern
- Interval Tree
- Booking service
- Energy observer
- Mobile alert integration

## Project Components

- **Mobile Application:** User-facing application developed using Expo.
- **Optimizer Module:** Java module containing campus booking, energy observation, and interval-related components.
- **Alert Bridge:** JavaScript component associated with alert integration.
- **Database Configuration:** Java database configuration component.

## Repository Structure

| Directory | Description |
|---|---|
| `EcoCampusAlert/` | Mobile application |
| `optimizer/` | Java backend and optimization components |
| `optimizer/src/` | Java source code |
| `optimizer/pom.xml` | Maven project configuration |

## Getting Started

### Prerequisites

- Node.js and npm
- Java JDK
- Maven
- Git
- Expo-compatible development environment

### Clone the Repository

```bash
git clone https://github.com/shannu2907/Eco-Campus-Alert.git
cd Eco-Campus-Alert
```

### Frontend Setup

```bash
cd EcoCampusAlert
npm install
npx expo start
```

### Backend Setup

Open another terminal:

```bash
cd optimizer
mvn clean install
```

Run the Java application using your IDE or configured Maven execution after verifying the project's entry point and runtime requirements.

## Project Objectives

- Explore intelligent campus resource management.
- Develop software components related to energy optimization.
- Integrate mobile application and Java backend technologies.
- Apply object-oriented programming and software design patterns.

## Developer

*Shanmukh Polamraju*

B.Tech Computer Science and Engineering  
**Big Data Analytics**

GitHub: [@shannu2907](https://github.com/shannu2907)

## Project Status

Under development.

---

Drop a star if you find this project interesting, feel free to explore the repository.
